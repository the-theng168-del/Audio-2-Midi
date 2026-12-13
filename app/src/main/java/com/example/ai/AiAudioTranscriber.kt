package com.example.ai

import android.util.Log
import com.example.audio.AudioDecoder
import com.example.audio.MidiPostProcessor
import com.example.audio.OfflineDspEngine
import com.example.model.ConversionOptions
import com.example.model.GmInstrument
import com.example.model.LoadedAudioClip
import com.example.model.MidiNoteEvent
import com.example.model.MidiProjectResult
import com.example.model.ProcessingEngine
import com.example.model.TranscriptionMode
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.UUID

private const val TAG = "AiAudioTranscriber"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class AiAudioTranscriber {

    private val transcriptionSchema = Schema.obj(
        properties = mapOf(
            "bpm" to Schema.integer(description = "Detected tempo in BPM (40 to 240)"),
            "detectedKey" to Schema.string(description = "Musical key, e.g. 'A Minor' or 'C Major'"),
            "suggestedInstrument" to Schema.enumeration(
                values = GmInstrument.entries.map { it.name },
                description = "Best matching General MIDI instrument enum name"
            ),
            "chordProgression" to Schema.array(
                items = Schema.string(),
                description = "Sequence of chord symbols detected across bars, e.g. Am, F, C, G"
            ),
            "insights" to Schema.string(description = "Concise 1-2 sentence musical transcription summary"),
            "notes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "midiNote" to Schema.integer(description = "MIDI pitch 0..127 (middle C = 60)"),
                        "startTimeMs" to Schema.integer(description = "Note onset time in milliseconds"),
                        "durationMs" to Schema.integer(description = "Note duration in milliseconds"),
                        "velocity" to Schema.integer(description = "Note velocity 1..127"),
                        "channel" to Schema.integer(description = "MIDI channel (0 for melodic, 9 for drums)"),
                        "confidence" to Schema.double(description = "Confidence 0.0..1.0")
                    )
                ),
                description = "Transcribed MIDI note events ordered chronologically"
            )
        ),
        optionalProperties = listOf("chordProgression", "insights")
    )

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = transcriptionSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    /**
     * Transcribes or refines an audio clip using Gemini multimodal AI via Firebase AI Logic.
     * In HYBRID_AI mode, local DSP candidate notes are supplied as harmonic/timing anchors for faster & cleaner accuracy.
     */
    suspend fun transcribeWithAi(
        clip: LoadedAudioClip,
        options: ConversionOptions,
        dspBaseline: MidiProjectResult? = null
    ): MidiProjectResult = withContext(Dispatchers.IO) {
        val startWall = System.currentTimeMillis()

        // Cap audio clip at 45s (~1.98 MB WAV) so inlineData stays fast and well below 20MB limit
        val wavBytes = AudioDecoder.encodeMonoWavBytes(
            samples = clip.pcmSamples,
            sampleRate = clip.sampleRate,
            maxSeconds = 45
        )

        val dspAnchorText = if (dspBaseline != null && dspBaseline.notes.isNotEmpty()) {
            val sampleNotes = dspBaseline.notes.take(80).joinToString(separator = "; ") { n ->
                "m=${n.midiNote}@${n.startTimeMs}ms(${n.durationMs}ms,v=${n.velocity})"
            }
            """
            Local DSP pre-analysis (use as timing/pitch anchor and refine out ghost harmonics, fix octaves, and fill missing chord tones):
            - DSP Estimated BPM: ${dspBaseline.bpm}
            - DSP Estimated Key: ${dspBaseline.detectedKey}
            - DSP Candidate Notes (${dspBaseline.notes.size} total, first 80): $sampleNotes
            """.trimIndent()
        } else {
            "No local DSP pre-analysis provided; transcribe directly from the audio."
        }

        val modeInstruction = when (options.transcriptionMode) {
            TranscriptionMode.MONOPHONIC -> "Focus on the primary monophonic melody/vocal/bass line on channel 0."
            TranscriptionMode.POLYPHONIC -> "Extract full polyphonic chords and melody notes accurately on channel 0."
            TranscriptionMode.PERCUSSION -> "Transcribe percussion hits onto GM Drum Channel 9 (36=Kick, 38=Snare, 42=Closed Hat, 46=Open Hat, 45=Tom, 49=Crash)."
            TranscriptionMode.FULL_ARRANGEMENT -> "Transcribe the full musical arrangement including chords, melody, and rhythmic accents."
        }

        val promptText = """
            You are an expert audio-to-MIDI music transcription engine.
            Analyze the attached audio clip ("${clip.title}", duration ${clip.durationMs} ms) and output precise MIDI note events.
            Rules:
            - $modeInstruction
            - Allowed MIDI pitch range: ${options.minMidiNote} to ${options.maxMidiNote}.
            - Minimum note duration: ${options.minNoteDurationMs} ms.
            - Time signature: ${options.timeSignatureNumerator}/${options.timeSignatureDenominator}.
            - ${if (options.autoDetectBpm) "Detect the true BPM accurately." else "Use target BPM: ${options.manualBpm}."}
            - Remove harmonic overtone ghost notes and spurious sub-30ms artifacts.
            - Return up to 160 of the most musically accurate notes covering the clip.
            $dspAnchorText
        """.trimIndent()

        val promptContent = content {
            inlineData(wavBytes, "audio/wav")
            text(promptText)
        }

        val rawJson = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("AI model returned an empty transcription response.")
        }

        val json = JSONObject(rawJson)
        val aiBpm = if (options.autoDetectBpm) {
            json.optInt("bpm", dspBaseline?.bpm ?: 120).coerceIn(40, 240)
        } else {
            options.manualBpm.coerceIn(40, 240)
        }
        val aiKey = json.optString("detectedKey", dspBaseline?.detectedKey ?: "C Major")
        val suggestedName = json.optString("suggestedInstrument", options.targetInstrument.name)
        val suggestedInstrument = GmInstrument.entries.find { it.name == suggestedName } ?: options.targetInstrument
        val insights = json.optString("insights", "").takeIf { it.isNotBlank() }

        val chordsJson = json.optJSONArray("chordProgression")
        val aiChords = if (chordsJson != null) {
            (0 until chordsJson.length()).mapNotNull { chordsJson.optString(it).takeIf { s -> s.isNotBlank() } }
        } else emptyList()

        val notesArray = json.optJSONArray("notes")
        val parsedNotes = mutableListOf<MidiNoteEvent>()
        if (notesArray != null) {
            for (i in 0 until notesArray.length()) {
                val obj = notesArray.optJSONObject(i) ?: continue
                val pitch = obj.optInt("midiNote", 60).coerceIn(0, 127)
                val startMs = obj.optLong("startTimeMs", 0L).coerceAtLeast(0L)
                val durMs = obj.optLong("durationMs", 150L).coerceAtLeast(30L)
                val vel = obj.optInt("velocity", 90).coerceIn(1, 127)
                val ch = obj.optInt("channel", options.targetInstrument.channel).coerceIn(0, 15)
                val conf = obj.optDouble("confidence", 0.92).toFloat().coerceIn(0f, 1f)
                parsedNotes += MidiNoteEvent(
                    id = UUID.randomUUID().toString(),
                    midiNote = pitch,
                    startTimeMs = startMs,
                    durationMs = durMs,
                    velocity = vel,
                    channel = ch,
                    confidence = conf,
                    instrumentName = suggestedInstrument.label
                )
            }
        }

        // If AI produced sparse notes on a long clip in hybrid mode, blend/fallback safely with post-processing
        val baseNotes = if (parsedNotes.isEmpty() && dspBaseline != null) {
            dspBaseline.notes
        } else {
            parsedNotes
        }

        val processed = MidiPostProcessor.processNotes(baseNotes, aiBpm, options)
        val elapsed = System.currentTimeMillis() - startWall

        MidiProjectResult(
            id = UUID.randomUUID().toString(),
            title = clip.title,
            sourceLabel = clip.title,
            bpm = aiBpm,
            detectedKey = aiKey.ifBlank { processed.detectedKey },
            timeSignature = "${options.timeSignatureNumerator}/${options.timeSignatureDenominator}",
            durationMs = maxOf(
                clip.durationMs,
                processed.notes.maxOfOrNull { it.startTimeMs + it.durationMs } ?: 0L
            ),
            notes = processed.notes,
            waveformPeaks = clip.waveformPeaks,
            engineUsed = if (options.engine == ProcessingEngine.HYBRID_AI) ProcessingEngine.HYBRID_AI else ProcessingEngine.AI_CLOUD,
            aiInsights = insights,
            chordProgression = aiChords.ifEmpty { processed.chordProgression },
            suggestedInstrument = suggestedInstrument,
            processingTimeMs = elapsed
        )
    }

    /**
     * Quick check for standalone Offline DSP fallback if needed outside the VM.
     */
    suspend fun transcribeOffline(clip: LoadedAudioClip, options: ConversionOptions): MidiProjectResult {
        return OfflineDspEngine.transcribeOffline(clip, options)
    }
}
