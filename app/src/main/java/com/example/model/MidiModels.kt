package com.example.model

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

enum class ProcessingEngine(val label: String, val subtitle: String) {
    HYBRID_AI("Hybrid AI + DSP", "Local pitch DSP refined by Gemini AI"),
    AI_CLOUD("AI Cloud Express", "Direct Gemini multimodal audio transcription"),
    OFFLINE_DSP("Offline Local DSP", "100% on-device YIN + FFT processing")
}

enum class TranscriptionMode(val label: String, val description: String) {
    POLYPHONIC("Polyphonic", "Chords, piano, guitar & multi-note audio"),
    MONOPHONIC("Monophonic", "Vocals, solo lead, flute & basslines"),
    PERCUSSION("Drum Map", "Beats & percussion mapped to GM Kit"),
    FULL_ARRANGEMENT("Auto / Full Mix", "Detect melody, harmony & groove")
}

enum class QuantizeGrid(val label: String, val subdivisionOfBeat: Double?) {
    OFF("Off (Human)", null),
    QUARTER("1/4 Note", 1.0),
    EIGHTH("1/8 Note", 2.0),
    SIXTEENTH("1/16 Note", 4.0),
    THIRTY_SECOND("1/32 Note", 8.0),
    EIGHTH_TRIPLET("1/8 Triplet", 3.0)
}

enum class MusicalScale(val label: String, val rootSemitone: Int?, val intervals: Set<Int>) {
    AUTO("Auto Detect", null, emptySet()),
    CHROMATIC("Chromatic (Off)", null, (0..11).toSet()),
    C_MAJOR("C Major", 0, setOf(0, 2, 4, 5, 7, 9, 11)),
    A_MINOR("A Minor", 9, setOf(0, 2, 4, 5, 7, 9, 11)),
    G_MAJOR("G Major", 7, setOf(0, 2, 4, 6, 7, 9, 11)),
    E_MINOR("E Minor", 4, setOf(0, 2, 4, 6, 7, 9, 11)),
    F_MAJOR("F Major", 5, setOf(0, 2, 4, 5, 7, 9, 10)),
    D_MINOR("D Minor", 2, setOf(0, 2, 4, 5, 7, 9, 10)),
    D_MAJOR("D Major", 2, setOf(1, 2, 4, 6, 7, 9, 11)),
    C_PENTATONIC("C Pentatonic", 0, setOf(0, 2, 4, 7, 9))
}

enum class VelocityCurve(val label: String) {
    DYNAMIC("Dynamic (Natural)"),
    SOFT("Soft & Smooth"),
    PUNCHY("Punchy Boost"),
    FIXED_100("Fixed (100)")
}

enum class GmInstrument(val program: Int, val label: String, val channel: Int = 0) {
    ACOUSTIC_GRAND_PIANO(0, "Acoustic Grand Piano"),
    ELECTRIC_PIANO(4, "Electric Piano"),
    HARPSICHORD(6, "Harpsichord"),
    ACOUSTIC_GUITAR(24, "Acoustic Guitar"),
    ELECTRIC_GUITAR(27, "Clean Electric Guitar"),
    ACOUSTIC_BASS(32, "Acoustic Bass"),
    ELECTRIC_BASS(33, "Fingered Electric Bass"),
    VIOLIN(40, "Solo Violin"),
    STRINGS(48, "String Ensemble"),
    TRUMPET(56, "Trumpet"),
    ALTO_SAX(65, "Alto Sax"),
    FLUTE(73, "Flute"),
    SYNTH_LEAD(80, "Square Synth Lead"),
    SYNTH_PAD(89, "Warm Synth Pad"),
    DRUM_KIT(0, "Standard Drum Kit (Ch 10)", channel = 9)
}

data class ConversionOptions(
    val engine: ProcessingEngine = ProcessingEngine.HYBRID_AI,
    val transcriptionMode: TranscriptionMode = TranscriptionMode.POLYPHONIC,
    val minMidiNote: Int = 36,
    val maxMidiNote: Int = 96,
    val sensitivity: Float = 0.55f,
    val minNoteDurationMs: Int = 80,
    val autoDetectBpm: Boolean = true,
    val manualBpm: Int = 120,
    val timeSignatureNumerator: Int = 4,
    val timeSignatureDenominator: Int = 4,
    val quantizeGrid: QuantizeGrid = QuantizeGrid.SIXTEENTH,
    val scaleSnap: MusicalScale = MusicalScale.AUTO,
    val extractPitchBend: Boolean = true,
    val velocityCurve: VelocityCurve = VelocityCurve.DYNAMIC,
    val transposeSemitones: Int = 0,
    val targetInstrument: GmInstrument = GmInstrument.ACOUSTIC_GRAND_PIANO,
    val removeGhostNotes: Boolean = true,
    val mergeRepeatedNotes: Boolean = false
)

data class MidiNoteEvent(
    val id: String,
    val midiNote: Int,
    val startTimeMs: Long,
    val durationMs: Long,
    val velocity: Int,
    val channel: Int = 0,
    val pitchBendCents: Int = 0,
    val confidence: Float = 0.9f,
    val instrumentName: String = "Piano"
)

data class MidiProjectResult(
    val id: String,
    val title: String,
    val sourceLabel: String,
    val bpm: Int,
    val detectedKey: String,
    val timeSignature: String,
    val durationMs: Long,
    val notes: List<MidiNoteEvent>,
    val waveformPeaks: List<Float>,
    val engineUsed: ProcessingEngine,
    val aiInsights: String? = null,
    val chordProgression: List<String> = emptyList(),
    val suggestedInstrument: GmInstrument = GmInstrument.ACOUSTIC_GRAND_PIANO,
    val processingTimeMs: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis()
)

enum class AudioSourceType {
    FILE,
    MICROPHONE,
    DEMO_SAMPLE
}

data class LoadedAudioClip(
    val id: String,
    val title: String,
    val sourceType: AudioSourceType,
    val sampleRate: Int,
    val pcmSamples: FloatArray,
    val durationMs: Long,
    val waveformPeaks: List<Float>,
    val originalMimeType: String = "audio/wav"
)

private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

fun midiNoteToName(midi: Int): String {
    val clamped = midi.coerceIn(0, 127)
    val octave = (clamped / 12) - 1
    return "${NOTE_NAMES[clamped % 12]}$octave"
}

fun isBlackKey(midi: Int): Boolean {
    return when (midi.mod(12)) {
        1, 3, 6, 8, 10 -> true
        else -> false
    }
}

fun frequencyToMidi(freqHz: Float): Float {
    if (freqHz <= 0f) return 0f
    return (69.0 + 12.0 * (ln(freqHz.toDouble() / 440.0) / ln(2.0))).toFloat()
}

fun midiToFrequency(midi: Float): Float {
    return (440.0 * 2.0.pow((midi - 69.0) / 12.0)).toFloat()
}

fun drumNoteLabel(midi: Int): String = when (midi) {
    35, 36 -> "Kick"
    38, 40 -> "Snare"
    42 -> "Closed Hat"
    46 -> "Open Hat"
    45, 47 -> "Tom"
    49, 51 -> "Cymbal"
    else -> midiNoteToName(midi)
}
