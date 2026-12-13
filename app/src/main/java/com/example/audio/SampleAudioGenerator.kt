package com.example.audio

import com.example.model.AudioSourceType
import com.example.model.LoadedAudioClip
import com.example.model.TranscriptionMode
import com.example.model.midiToFrequency
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

data class DemoSamplePreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val recommendedMode: TranscriptionMode,
    val bpm: Int
)

object SampleAudioGenerator {

    private const val SAMPLE_RATE = 22050

    val presets = listOf(
        DemoSamplePreset(
            id = "demo_chords",
            title = "Neon Piano Chords",
            subtitle = "Am - F - C - G polyphonic keys (110 BPM)",
            recommendedMode = TranscriptionMode.POLYPHONIC,
            bpm = 110
        ),
        DemoSamplePreset(
            id = "demo_melody",
            title = "Synth Lead Melody",
            subtitle = "Expressive solo lead in C Major (120 BPM)",
            recommendedMode = TranscriptionMode.MONOPHONIC,
            bpm = 120
        ),
        DemoSamplePreset(
            id = "demo_arpeggio",
            title = "Acoustic Guitar Arp",
            subtitle = "Plucked G major fingerpicking (100 BPM)",
            recommendedMode = TranscriptionMode.POLYPHONIC,
            bpm = 100
        ),
        DemoSamplePreset(
            id = "demo_drums",
            title = "Studio Drum Groove",
            subtitle = "Kick, snare & hi-hat 4/4 pattern (115 BPM)",
            recommendedMode = TranscriptionMode.PERCUSSION,
            bpm = 115
        )
    )

    fun generateDemoClip(presetId: String): LoadedAudioClip {
        val preset = presets.find { it.id == presetId } ?: presets.first()
        val samples = when (preset.id) {
            "demo_chords" -> synthesizePianoChords()
            "demo_melody" -> synthesizeSoloMelody()
            "demo_arpeggio" -> synthesizeGuitarArpeggio()
            "demo_drums" -> synthesizeDrumGroove()
            else -> synthesizePianoChords()
        }
        val durationMs = ((samples.size.toDouble() / SAMPLE_RATE) * 1000.0).toLong()
        val peaks = AudioDecoder.computeWaveformPeaks(samples, 120)
        return LoadedAudioClip(
            id = UUID.randomUUID().toString(),
            title = preset.title,
            sourceType = AudioSourceType.DEMO_SAMPLE,
            sampleRate = SAMPLE_RATE,
            pcmSamples = samples,
            durationMs = durationMs,
            waveformPeaks = peaks,
            originalMimeType = "audio/wav"
        )
    }

    private fun synthesizePianoChords(): FloatArray {
        val totalSec = 4.4
        val buf = FloatArray((SAMPLE_RATE * totalSec).toInt())
        val chords = listOf(
            listOf(57, 60, 64, 69), // Am
            listOf(53, 57, 60, 65), // F
            listOf(48, 60, 64, 67), // C
            listOf(55, 59, 62, 67)  // G
        )
        val chordDur = 1.05
        chords.forEachIndexed { idx, notes ->
            val startSec = idx * 1.09
            for (midi in notes) {
                addTone(buf, startSec, chordDur, midiToFrequency(midi.toFloat()), amp = 0.20f, harmonics = 3, decay = 2.2)
            }
        }
        normalize(buf)
        return buf
    }

    private fun synthesizeSoloMelody(): FloatArray {
        val totalSec = 4.0
        val buf = FloatArray((SAMPLE_RATE * totalSec).toInt())
        // Catchy 8-note melody in C major: E5 G5 A5 G5 E5 D5 C5 D5
        val notes = listOf(
            Triple(0.0, 0.45, 76),
            Triple(0.50, 0.45, 79),
            Triple(1.00, 0.45, 81),
            Triple(1.50, 0.45, 79),
            Triple(2.00, 0.45, 76),
            Triple(2.50, 0.45, 74),
            Triple(3.00, 0.45, 72),
            Triple(3.50, 0.45, 74)
        )
        for ((start, dur, midi) in notes) {
            addTone(buf, start, dur, midiToFrequency(midi.toFloat()), amp = 0.65f, harmonics = 2, decay = 3.0)
        }
        normalize(buf)
        return buf
    }

    private fun synthesizeGuitarArpeggio(): FloatArray {
        val totalSec = 4.8
        val buf = FloatArray((SAMPLE_RATE * totalSec).toInt())
        val pattern = listOf(55, 59, 62, 67, 71, 67, 62, 59, 52, 59, 64, 67, 71, 67, 64, 59)
        val step = 0.29
        pattern.forEachIndexed { idx, midi ->
            addTone(buf, idx * step, 0.55, midiToFrequency(midi.toFloat()), amp = 0.35f, harmonics = 4, decay = 4.2)
        }
        normalize(buf)
        return buf
    }

    private fun synthesizeDrumGroove(): FloatArray {
        val totalSec = 4.17 // 2 bars at 115 BPM
        val buf = FloatArray((SAMPLE_RATE * totalSec).toInt())
        val eighth = 60.0 / 115.0 / 2.0
        val rng = Random(42)

        for (step in 0 until 16) {
            val t = step * eighth
            val startIdx = (t * SAMPLE_RATE).toInt()
            // Kick on 0, 6, 8, 14
            if (step in listOf(0, 6, 8, 14)) {
                val len = (0.22 * SAMPLE_RATE).toInt()
                for (i in 0 until len) {
                    val idx = startIdx + i
                    if (idx >= buf.size) break
                    val sec = i.toDouble() / SAMPLE_RATE
                    val freq = 135.0 * exp(-sec * 18.0) + 46.0
                    val env = exp(-sec * 14.0)
                    buf[idx] += (sin(2.0 * PI * freq * sec) * env * 0.9).toFloat()
                }
            }
            // Snare on 4, 12
            if (step == 4 || step == 12) {
                val len = (0.18 * SAMPLE_RATE).toInt()
                for (i in 0 until len) {
                    val idx = startIdx + i
                    if (idx >= buf.size) break
                    val sec = i.toDouble() / SAMPLE_RATE
                    val env = exp(-sec * 22.0)
                    val tone = sin(2.0 * PI * 195.0 * sec) * 0.45
                    val noise = (rng.nextFloat() * 2f - 1f) * 0.65
                    buf[idx] += ((tone + noise) * env * 0.75).toFloat()
                }
            }
            // Hi-hat on every even step
            if (step % 2 == 0) {
                val len = (0.07 * SAMPLE_RATE).toInt()
                for (i in 0 until len) {
                    val idx = startIdx + i
                    if (idx >= buf.size) break
                    val sec = i.toDouble() / SAMPLE_RATE
                    val env = exp(-sec * 55.0)
                    val hp = (rng.nextFloat() * 2f - 1f) - (rng.nextFloat() * 2f - 1f) * 0.5f
                    buf[idx] += (hp * env * 0.35).toFloat()
                }
            }
        }
        normalize(buf)
        return buf
    }

    private fun addTone(
        buf: FloatArray,
        startSec: Double,
        durSec: Double,
        freqHz: Float,
        amp: Float,
        harmonics: Int,
        decay: Double
    ) {
        val startIdx = (startSec * SAMPLE_RATE).toInt()
        val len = (durSec * SAMPLE_RATE).toInt()
        for (i in 0 until len) {
            val idx = startIdx + i
            if (idx !in buf.indices) continue
            val t = i.toDouble() / SAMPLE_RATE
            val attack = (t / 0.012).coerceAtMost(1.0)
            val release = if (t > durSec - 0.04) ((durSec - t) / 0.04).coerceIn(0.0, 1.0) else 1.0
            val env = attack * release * exp(-t * decay)
            var sample = 0.0
            for (h in 1..harmonics) {
                sample += sin(2.0 * PI * freqHz * h * t) / h.toDouble()
            }
            buf[idx] += (sample * env * amp).toFloat()
        }
    }

    private fun normalize(buf: FloatArray) {
        var peak = 0f
        for (s in buf) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        if (peak > 0.001f) {
            val gain = 0.88f / peak
            for (i in buf.indices) {
                buf[i] *= gain
            }
        }
    }
}
