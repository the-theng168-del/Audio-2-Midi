package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.model.GmInstrument
import com.example.model.MidiNoteEvent
import com.example.model.MidiProjectResult
import com.example.model.midiToFrequency
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

enum class PlaybackSource {
    MIDI,
    ORIGINAL_AUDIO
}

class MidiSynthPlayer(private val scope: CoroutineScope) {

    private val sampleRate = 22050
    private var playJob: Job? = null
    private var previewJob: Job? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playheadMs = MutableStateFlow(0L)
    val playheadMs: StateFlow<Long> = _playheadMs.asStateFlow()

    private val _activeSource = MutableStateFlow(PlaybackSource.MIDI)
    val activeSource: StateFlow<PlaybackSource> = _activeSource.asStateFlow()

    fun setPlaybackSource(source: PlaybackSource) {
        _activeSource.value = source
    }

    fun playMidi(project: MidiProjectResult, instrument: GmInstrument, startFromMs: Long = 0L) {
        stop()
        _activeSource.value = PlaybackSource.MIDI
        val totalMs = (project.notes.maxOfOrNull { it.startTimeMs + it.durationMs } ?: project.durationMs)
            .coerceAtLeast(500L)

        playJob = scope.launch(Dispatchers.Default) {
            _isPlaying.value = true
            _playheadMs.value = startFromMs

            val rendered = renderMidiToPcm(project.notes, totalMs, instrument)
            streamPcm(rendered, sampleRate, startFromMs, totalMs)
        }
    }

    fun playOriginalAudio(pcmSamples: FloatArray, srcSampleRate: Int, startFromMs: Long = 0L) {
        stop()
        _activeSource.value = PlaybackSource.ORIGINAL_AUDIO
        val durationMs = ((pcmSamples.size.toDouble() / srcSampleRate) * 1000.0).toLong().coerceAtLeast(100L)

        playJob = scope.launch(Dispatchers.Default) {
            _isPlaying.value = true
            _playheadMs.value = startFromMs
            val resampled = AudioDecoder.resampleLinear(pcmSamples, srcSampleRate, sampleRate)
            streamPcm(resampled, sampleRate, startFromMs, durationMs)
        }
    }

    fun previewSingleNote(midiNote: Int, instrument: GmInstrument) {
        previewJob?.cancel()
        previewJob = scope.launch(Dispatchers.Default) {
            val single = listOf(
                MidiNoteEvent(
                    id = "preview",
                    midiNote = midiNote,
                    startTimeMs = 0L,
                    durationMs = 360L,
                    velocity = 105,
                    channel = instrument.channel
                )
            )
            val pcm = renderMidiToPcm(single, 450L, instrument)
            streamPcm(pcm, sampleRate, 0L, 450L, updatePlayhead = false)
        }
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        _isPlaying.value = false
    }

    fun seekTo(ms: Long) {
        _playheadMs.value = ms.coerceAtLeast(0L)
    }

    private suspend fun kotlinx.coroutines.CoroutineScope.streamPcm(
        pcm: FloatArray,
        rate: Int,
        startFromMs: Long,
        totalMs: Long,
        updatePlayhead: Boolean = true
    ) {
        val minBufBytes = AudioTrack.getMinBufferSize(
            rate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBufBytes * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        try {
            track.play()
            val startIdx = ((startFromMs / 1000.0) * rate).toInt().coerceIn(0, pcm.size)
            val chunkSize = 1024
            val shortChunk = ShortArray(chunkSize)
            var idx = startIdx
            while (isActive && idx < pcm.size) {
                val count = min(chunkSize, pcm.size - idx)
                for (i in 0 until count) {
                    shortChunk[i] = (pcm[idx + i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                }
                track.write(shortChunk, 0, count)
                idx += count
                if (updatePlayhead) {
                    _playheadMs.value = ((idx.toDouble() / rate) * 1000.0).toLong().coerceAtMost(totalMs)
                }
            }
            if (isActive && updatePlayhead) {
                _playheadMs.value = 0L
            }
        } finally {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
            if (updatePlayhead) {
                _isPlaying.value = false
            }
        }
    }

    private fun renderMidiToPcm(
        notes: List<MidiNoteEvent>,
        totalMs: Long,
        instrument: GmInstrument
    ): FloatArray {
        val totalSamples = ((totalMs / 1000.0) * sampleRate).toInt().coerceAtLeast(sampleRate / 2)
        val out = FloatArray(totalSamples + sampleRate / 4)
        val rng = Random(7)

        for (note in notes) {
            val startSample = ((note.startTimeMs / 1000.0) * sampleRate).toInt().coerceAtLeast(0)
            val durSec = (note.durationMs / 1000.0).coerceAtLeast(0.05)
            val amp = (note.velocity / 127f) * 0.35f

            if (note.channel == 9) {
                synthesizeDrumHit(out, startSample, note.midiNote, amp, rng)
            } else {
                val freq = midiToFrequency(note.midiNote + note.pitchBendCents / 100f)
                val lenSamples = ((durSec + 0.12) * sampleRate).toInt()
                for (i in 0 until lenSamples) {
                    val idx = startSample + i
                    if (idx >= out.size) break
                    val t = i.toDouble() / sampleRate
                    val attack = (t / 0.01).coerceAtMost(1.0)
                    val release = if (t > durSec) exp(-(t - durSec) * 18.0) else 1.0
                    val bodyDecay = when (instrument) {
                        GmInstrument.SYNTH_PAD, GmInstrument.STRINGS, GmInstrument.VIOLIN, GmInstrument.FLUTE -> 0.4
                        GmInstrument.ACOUSTIC_GUITAR, GmInstrument.HARPSICHORD -> 3.6
                        GmInstrument.ACOUSTIC_BASS, GmInstrument.ELECTRIC_BASS -> 2.4
                        else -> 2.2
                    }
                    val env = attack * release * exp(-t * bodyDecay)
                    val wave = when (instrument) {
                        GmInstrument.SYNTH_LEAD -> {
                            // Soft square-ish harmonics
                            sin(2 * PI * freq * t) + 0.33 * sin(2 * PI * freq * 3 * t) + 0.2 * sin(2 * PI * freq * 5 * t)
                        }
                        GmInstrument.ELECTRIC_PIANO -> {
                            sin(2 * PI * freq * t) + 0.35 * sin(2 * PI * freq * 2 * t) * exp(-t * 6.0) + 0.2 * sin(2 * PI * freq * 4 * t) * exp(-t * 14.0)
                        }
                        GmInstrument.ACOUSTIC_BASS, GmInstrument.ELECTRIC_BASS -> {
                            sin(2 * PI * freq * t) + 0.45 * sin(2 * PI * freq * 2 * t) + 0.15 * sin(2 * PI * freq * 3 * t)
                        }
                        else -> {
                            sin(2 * PI * freq * t) + 0.45 * sin(2 * PI * freq * 2 * t) + 0.22 * sin(2 * PI * freq * 3 * t)
                        }
                    }
                    out[idx] += (wave * env * amp).toFloat()
                }
            }
        }

        // Soft limiter to prevent clipping on dense chords
        for (i in out.indices) {
            val s = out[i]
            if (s > 0.92f) out[i] = 0.92f + (s - 0.92f) * 0.2f
            else if (s < -0.92f) out[i] = -0.92f + (s + 0.92f) * 0.2f
            out[i] = out[i].coerceIn(-0.98f, 0.98f)
        }
        return out
    }

    private fun synthesizeDrumHit(
        out: FloatArray,
        startSample: Int,
        midi: Int,
        amp: Float,
        rng: Random
    ) {
        when (midi) {
            35, 36 -> {
                val len = (0.20 * sampleRate).toInt()
                for (i in 0 until len) {
                    val idx = startSample + i
                    if (idx >= out.size) break
                    val t = i.toDouble() / sampleRate
                    val f = 130.0 * exp(-t * 20.0) + 48.0
                    out[idx] += (sin(2 * PI * f * t) * exp(-t * 14.0) * amp * 2.1).toFloat()
                }
            }
            38, 40 -> {
                val len = (0.16 * sampleRate).toInt()
                for (i in 0 until len) {
                    val idx = startSample + i
                    if (idx >= out.size) break
                    val t = i.toDouble() / sampleRate
                    val tone = sin(2 * PI * 190.0 * t) * 0.45
                    val noise = (rng.nextFloat() * 2f - 1f) * 0.65
                    out[idx] += ((tone + noise) * exp(-t * 20.0) * amp * 1.8).toFloat()
                }
            }
            else -> {
                val len = (0.07 * sampleRate).toInt()
                for (i in 0 until len) {
                    val idx = startSample + i
                    if (idx >= out.size) break
                    val t = i.toDouble() / sampleRate
                    val noise = (rng.nextFloat() * 2f - 1f) - (rng.nextFloat() * 2f - 1f) * 0.5f
                    out[idx] += (noise * exp(-t * 50.0) * amp * 1.3).toFloat()
                }
            }
        }
    }
}
