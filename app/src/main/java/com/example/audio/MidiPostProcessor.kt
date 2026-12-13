package com.example.audio

import com.example.model.ConversionOptions
import com.example.model.MidiNoteEvent
import com.example.model.MusicalScale
import com.example.model.QuantizeGrid
import com.example.model.TranscriptionMode
import com.example.model.VelocityCurve
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

object MidiPostProcessor {

    private val MAJOR_PROFILE = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR_PROFILE = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)
    private val PITCH_CLASS_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    data class ProcessedNotesResult(
        val notes: List<MidiNoteEvent>,
        val detectedKey: String,
        val chordProgression: List<String>
    )

    fun processNotes(
        rawNotes: List<MidiNoteEvent>,
        bpm: Int,
        options: ConversionOptions
    ): ProcessedNotesResult {
        if (rawNotes.isEmpty()) {
            return ProcessedNotesResult(
                notes = emptyList(),
                detectedKey = "C Major",
                chordProgression = emptyList()
            )
        }

        val minDur = options.minNoteDurationMs.toLong()
        val isDrum = options.transcriptionMode == TranscriptionMode.PERCUSSION ||
            options.targetInstrument.channel == 9

        // 1. Filter by pitch range, ghost notes, and minimum duration
        val confidenceCutoff = if (options.removeGhostNotes) {
            (0.95f - options.sensitivity).coerceIn(0.15f, 0.7f)
        } else {
            (0.85f - options.sensitivity).coerceIn(0.05f, 0.55f)
        }

        var filtered = rawNotes.filter { note ->
            val pitchOk = isDrum || note.midiNote in options.minMidiNote..options.maxMidiNote
            val durOk = note.durationMs >= minDur
            val confOk = note.confidence >= confidenceCutoff
            pitchOk && durOk && confOk
        }

        if (filtered.isEmpty() && rawNotes.isNotEmpty()) {
            // Keep strongest notes so user isn't left empty when sensitivity is strict
            filtered = rawNotes.sortedByDescending { it.confidence }.take(max(1, rawNotes.size / 3))
        }

        // 2. Detect musical key using Krumhansl-Schmuckler pitch class histogram
        val (detectedKey, detectedPitchClasses) = detectKeyAndScale(filtered)

        // 3. Apply Scale Snap (if not drum mode)
        val snapped = if (isDrum || options.scaleSnap == MusicalScale.CHROMATIC) {
            filtered
        } else {
            val allowedClasses = when (options.scaleSnap) {
                MusicalScale.AUTO -> detectedPitchClasses
                else -> options.scaleSnap.intervals
            }
            if (allowedClasses.isEmpty()) filtered else filtered.map { note ->
                val snappedPitch = snapMidiToScale(note.midiNote, allowedClasses)
                note.copy(midiNote = snappedPitch)
            }
        }

        // 4. Quantize start times and durations to grid
        val quantized = if (options.quantizeGrid == QuantizeGrid.OFF || bpm <= 0) {
            snapped
        } else {
            val beatMs = 60_000.0 / bpm.toDouble()
            val gridMs = beatMs / (options.quantizeGrid.subdivisionOfBeat ?: 4.0)
            snapped.map { note ->
                val qStart = ((note.startTimeMs / gridMs).roundToLong() * gridMs).roundToLong().coerceAtLeast(0L)
                val steps = max(1L, (note.durationMs / gridMs).roundToLong())
                val qDur = (steps * gridMs).roundToLong().coerceAtLeast(minDur)
                note.copy(startTimeMs = qStart, durationMs = qDur)
            }
        }

        // 5. Transpose + Velocity Curve + Target Channel/Instrument
        val shaped = quantized.map { note ->
            val transposed = if (isDrum) {
                note.midiNote
            } else {
                (note.midiNote + options.transposeSemitones).coerceIn(0, 127)
            }
            val newVel = shapeVelocity(note.velocity, options.velocityCurve)
            val channel = if (isDrum) 9 else options.targetInstrument.channel
            val bend = if (options.extractPitchBend && !isDrum) note.pitchBendCents else 0
            note.copy(
                midiNote = transposed,
                velocity = newVel,
                channel = channel,
                pitchBendCents = bend,
                instrumentName = options.targetInstrument.label
            )
        }.sortedWith(compareBy<MidiNoteEvent> { it.startTimeMs }.thenBy { it.midiNote })

        // 6. Optional merge repeated adjacent notes of same pitch
        val finalNotes = if (options.mergeRepeatedNotes && !isDrum) {
            mergeRepeated(shaped)
        } else {
            shaped
        }

        val chords = estimateChordProgression(finalNotes, bpm, isDrum)
        return ProcessedNotesResult(
            notes = finalNotes,
            detectedKey = detectedKey,
            chordProgression = chords
        )
    }

    private fun shapeVelocity(rawVelocity: Int, curve: VelocityCurve): Int {
        val norm = (rawVelocity.coerceIn(1, 127)) / 127.0
        val out = when (curve) {
            VelocityCurve.DYNAMIC -> norm
            VelocityCurve.SOFT -> norm.pow(1.4) * 0.85
            VelocityCurve.PUNCHY -> norm.pow(0.65).coerceAtMost(1.0)
            VelocityCurve.FIXED_100 -> 100.0 / 127.0
        }
        return (out * 127.0).roundToInt().coerceIn(18, 127)
    }

    private fun snapMidiToScale(midi: Int, allowedPitchClasses: Set<Int>): Int {
        val pc = midi.mod(12)
        if (pc in allowedPitchClasses) return midi
        for (offset in 1..6) {
            if ((midi + offset).mod(12) in allowedPitchClasses) return (midi + offset).coerceAtMost(127)
            if ((midi - offset).mod(12) in allowedPitchClasses) return (midi - offset).coerceAtLeast(0)
        }
        return midi
    }

    private fun mergeRepeated(notes: List<MidiNoteEvent>): List<MidiNoteEvent> {
        if (notes.size <= 1) return notes
        val out = mutableListOf<MidiNoteEvent>()
        val activeByPitch = mutableMapOf<Int, MidiNoteEvent>()
        for (note in notes) {
            val prev = activeByPitch[note.midiNote]
            if (prev != null && note.startTimeMs <= prev.startTimeMs + prev.durationMs + 45L) {
                val mergedEnd = max(prev.startTimeMs + prev.durationMs, note.startTimeMs + note.durationMs)
                val merged = prev.copy(
                    durationMs = mergedEnd - prev.startTimeMs,
                    velocity = max(prev.velocity, note.velocity)
                )
                activeByPitch[note.midiNote] = merged
            } else {
                if (prev != null) out.add(prev)
                activeByPitch[note.midiNote] = note
            }
        }
        out.addAll(activeByPitch.values)
        return out.sortedWith(compareBy<MidiNoteEvent> { it.startTimeMs }.thenBy { it.midiNote })
    }

    fun detectKeyAndScale(notes: List<MidiNoteEvent>): Pair<String, Set<Int>> {
        val hist = DoubleArray(12)
        for (n in notes) {
            if (n.channel == 9) continue
            val weight = (n.durationMs.coerceAtLeast(50L) / 1000.0) * (n.velocity / 127.0)
            hist[n.midiNote.mod(12)] += weight
        }
        if (hist.sum() <= 0.0) {
            return "C Major" to setOf(0, 2, 4, 5, 7, 9, 11)
        }

        var bestScore = Double.NEGATIVE_INFINITY
        var bestName = "C Major"
        var bestSet = setOf(0, 2, 4, 5, 7, 9, 11)

        val majorIntervals = intArrayOf(0, 2, 4, 5, 7, 9, 11)
        val minorIntervals = intArrayOf(0, 2, 3, 5, 7, 8, 10)

        for (root in 0 until 12) {
            var majScore = 0.0
            var minScore = 0.0
            for (i in 0 until 12) {
                val pc = (root + i) % 12
                majScore += hist[pc] * MAJOR_PROFILE[i]
                minScore += hist[pc] * MINOR_PROFILE[i]
            }
            if (majScore > bestScore) {
                bestScore = majScore
                bestName = "${PITCH_CLASS_NAMES[root]} Major"
                bestSet = majorIntervals.map { (root + it) % 12 }.toSet()
            }
            if (minScore > bestScore) {
                bestScore = minScore
                bestName = "${PITCH_CLASS_NAMES[root]} Minor"
                bestSet = minorIntervals.map { (root + it) % 12 }.toSet()
            }
        }
        return bestName to bestSet
    }

    private fun estimateChordProgression(
        notes: List<MidiNoteEvent>,
        bpm: Int,
        isDrum: Boolean
    ): List<String> {
        if (isDrum || notes.isEmpty()) return emptyList()
        val barMs = ((60_000.0 / bpm.coerceIn(40, 240)) * 4.0).toLong().coerceAtLeast(500L)
        val maxTime = notes.maxOf { it.startTimeMs + it.durationMs }
        val numBars = ((maxTime / barMs) + 1).toInt().coerceIn(1, 16)
        val chords = mutableListOf<String>()

        for (bar in 0 until numBars) {
            val barStart = bar * barMs
            val barEnd = barStart + barMs
            val pcs = IntArray(12)
            for (n in notes) {
                val overlap = min(barEnd, n.startTimeMs + n.durationMs) - max(barStart, n.startTimeMs)
                if (overlap > 0) {
                    pcs[n.midiNote.mod(12)] += overlap.toInt()
                }
            }
            val chord = matchTriad(pcs)
            if (chord != null && (chords.isEmpty() || chords.last() != chord)) {
                chords.add(chord)
            }
        }
        return chords.take(8)
    }

    private fun matchTriad(pcs: IntArray): String? {
        if (pcs.sum() == 0) return null
        var bestRoot = 0
        var bestIsMinor = false
        var bestScore = Int.MIN_VALUE
        for (root in 0 until 12) {
            val maj = pcs[root] * 2 + pcs[(root + 4) % 12] + pcs[(root + 7) % 12]
            val min = pcs[root] * 2 + pcs[(root + 3) % 12] + pcs[(root + 7) % 12]
            if (maj > bestScore) {
                bestScore = maj
                bestRoot = root
                bestIsMinor = false
            }
            if (min > bestScore) {
                bestScore = min
                bestRoot = root
                bestIsMinor = true
            }
        }
        return "${PITCH_CLASS_NAMES[bestRoot]}${if (bestIsMinor) "m" else ""}"
    }
}
