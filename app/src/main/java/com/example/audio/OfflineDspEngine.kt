package com.example.audio

import com.example.model.ConversionOptions
import com.example.model.LoadedAudioClip
import com.example.model.MidiNoteEvent
import com.example.model.MidiProjectResult
import com.example.model.ProcessingEngine
import com.example.model.TranscriptionMode
import com.example.model.frequencyToMidi
import com.example.model.midiToFrequency
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 100% On-Device Offline DSP Audio-to-MIDI Transcription Engine.
 * Combines YIN monophonic pitch tracking, Radix-2 FFT Harmonic Salience polyphonic detection,
 * spectral-band percussion onset tracking, and onset-autocorrelation BPM estimation.
 */
object OfflineDspEngine {

    private const val FRAME_SIZE = 2048
    private const val HOP_SIZE = 512 // ~23.2 ms at 22050 Hz

    suspend fun transcribeOffline(
        clip: LoadedAudioClip,
        options: ConversionOptions
    ): MidiProjectResult = withContext(Dispatchers.Default) {
        val startWall = System.currentTimeMillis()
        val samples = clip.pcmSamples
        val sampleRate = clip.sampleRate

        val estimatedBpm = if (options.autoDetectBpm) {
            estimateBpm(samples, sampleRate)
        } else {
            options.manualBpm.coerceIn(40, 240)
        }

        val rawNotes = when (options.transcriptionMode) {
            TranscriptionMode.MONOPHONIC -> detectMonophonicYin(samples, sampleRate, options)
            TranscriptionMode.PERCUSSION -> detectPercussionOnsets(samples, sampleRate, options)
            TranscriptionMode.POLYPHONIC,
            TranscriptionMode.FULL_ARRANGEMENT -> detectPolyphonicFft(samples, sampleRate, options)
        }

        val processed = MidiPostProcessor.processNotes(rawNotes, estimatedBpm, options)
        val elapsed = System.currentTimeMillis() - startWall

        MidiProjectResult(
            id = UUID.randomUUID().toString(),
            title = clip.title,
            sourceLabel = clip.title,
            bpm = estimatedBpm,
            detectedKey = processed.detectedKey,
            timeSignature = "${options.timeSignatureNumerator}/${options.timeSignatureDenominator}",
            durationMs = clip.durationMs,
            notes = processed.notes,
            waveformPeaks = clip.waveformPeaks,
            engineUsed = ProcessingEngine.OFFLINE_DSP,
            aiInsights = null,
            chordProgression = processed.chordProgression,
            suggestedInstrument = options.targetInstrument,
            processingTimeMs = elapsed
        )
    }

    /**
     * Quick real-time monophonic pitch detection for live microphone monitor.
     * Returns Pair(midiNote, frequencyHz) or null if silent/unpitched.
     */
    fun detectLivePitch(frame: FloatArray, sampleRate: Int): Pair<Int, Float>? {
        if (frame.size < 1024) return null
        var rms = 0f
        for (s in frame) rms += s * s
        rms = sqrt(rms / frame.size)
        if (rms < 0.015f) return null
        val (freq, conf) = yinPitch(frame, 0, min(2048, frame.size), sampleRate)
        if (freq <= 0f || conf < 0.55f) return null
        val midi = frequencyToMidi(freq).roundToInt().coerceIn(21, 108)
        return midi to freq
    }

    private fun detectMonophonicYin(
        samples: FloatArray,
        sampleRate: Int,
        options: ConversionOptions
    ): List<MidiNoteEvent> {
        if (samples.size < FRAME_SIZE) return emptyList()

        val energyGate = (0.045f - options.sensitivity * 0.038f).coerceIn(0.005f, 0.05f)
        val hopMs = (HOP_SIZE.toDouble() / sampleRate) * 1000.0
        val notes = mutableListOf<MidiNoteEvent>()

        var activeMidi: Int? = null
        var activeStartFrame = 0
        var activeVelSum = 0.0
        var activeConfSum = 0.0
        var activeBendSum = 0.0
        var activeFrames = 0
        var prevRms = 0f

        var frameIdx = 0
        var offset = 0
        while (offset + FRAME_SIZE <= samples.size) {
            val rms = computeRms(samples, offset, FRAME_SIZE)
            val isOnset = rms > prevRms * 1.45f && rms > energyGate * 1.5f
            prevRms = rms

            if (rms >= energyGate) {
                val (freq, conf) = yinPitch(samples, offset, FRAME_SIZE, sampleRate)
                if (freq in 50f..3500f && conf >= 0.45f) {
                    val exactMidi = frequencyToMidi(freq)
                    val midi = exactMidi.roundToInt()
                    val cents = ((exactMidi - midi) * 100f).roundToInt().coerceIn(-50, 50)
                    val vel = ((rms * 360f).roundToInt()).coerceIn(28, 127)

                    val cur = activeMidi
                    if (cur == midi && !isOnset) {
                        activeVelSum += vel
                        activeConfSum += conf
                        activeBendSum += cents
                        activeFrames++
                    } else {
                        if (cur != null && activeFrames > 0) {
                            val startMs = (activeStartFrame * hopMs).toLong()
                            val durMs = (activeFrames * hopMs).toLong()
                            notes += MidiNoteEvent(
                                id = UUID.randomUUID().toString(),
                                midiNote = cur,
                                startTimeMs = startMs,
                                durationMs = durMs,
                                velocity = (activeVelSum / activeFrames).roundToInt().coerceIn(25, 127),
                                pitchBendCents = (activeBendSum / activeFrames).roundToInt(),
                                confidence = (activeConfSum / activeFrames).toFloat().coerceIn(0f, 1f)
                            )
                        }
                        activeMidi = midi
                        activeStartFrame = frameIdx
                        activeVelSum = vel.toDouble()
                        activeConfSum = conf.toDouble()
                        activeBendSum = cents.toDouble()
                        activeFrames = 1
                    }
                } else {
                    flushMonophonic(activeMidi, activeStartFrame, activeFrames, activeVelSum, activeConfSum, activeBendSum, hopMs, notes)
                    activeMidi = null
                    activeFrames = 0
                }
            } else {
                flushMonophonic(activeMidi, activeStartFrame, activeFrames, activeVelSum, activeConfSum, activeBendSum, hopMs, notes)
                activeMidi = null
                activeFrames = 0
            }

            offset += HOP_SIZE
            frameIdx++
        }

        flushMonophonic(activeMidi, activeStartFrame, activeFrames, activeVelSum, activeConfSum, activeBendSum, hopMs, notes)
        return notes
    }

    private fun flushMonophonic(
        activeMidi: Int?,
        activeStartFrame: Int,
        activeFrames: Int,
        velSum: Double,
        confSum: Double,
        bendSum: Double,
        hopMs: Double,
        out: MutableList<MidiNoteEvent>
    ) {
        if (activeMidi != null && activeFrames > 0) {
            out += MidiNoteEvent(
                id = UUID.randomUUID().toString(),
                midiNote = activeMidi,
                startTimeMs = (activeStartFrame * hopMs).toLong(),
                durationMs = (activeFrames * hopMs).toLong(),
                velocity = (velSum / activeFrames).roundToInt().coerceIn(25, 127),
                pitchBendCents = (bendSum / activeFrames).roundToInt(),
                confidence = (confSum / activeFrames).toFloat().coerceIn(0f, 1f)
            )
        }
    }

    private fun yinPitch(
        samples: FloatArray,
        offset: Int,
        windowSize: Int,
        sampleRate: Int
    ): Pair<Float, Float> {
        val half = windowSize / 2
        val minTau = max(2, sampleRate / 1800)
        val maxTau = min(half - 1, sampleRate / 55)
        if (maxTau <= minTau) return 0f to 0f

        val diff = FloatArray(maxTau + 1)
        for (tau in minTau..maxTau) {
            var sum = 0f
            for (j in 0 until half) {
                val d = samples[offset + j] - samples[offset + j + tau]
                sum += d * d
            }
            diff[tau] = sum
        }

        val cmndf = FloatArray(maxTau + 1)
        cmndf[0] = 1f
        var runningSum = 0f
        for (tau in 1..maxTau) {
            runningSum += diff[tau]
            cmndf[tau] = if (runningSum > 1e-7f) diff[tau] * tau / runningSum else 1f
        }

        val threshold = 0.16f
        var bestTau = -1
        for (tau in minTau..maxTau) {
            if (cmndf[tau] < threshold) {
                var t = tau
                while (t + 1 <= maxTau && cmndf[t + 1] < cmndf[t]) {
                    t++
                }
                bestTau = t
                break
            }
        }

        if (bestTau == -1) {
            var minVal = Float.MAX_VALUE
            for (tau in minTau..maxTau) {
                if (cmndf[tau] < minVal) {
                    minVal = cmndf[tau]
                    bestTau = tau
                }
            }
            if (minVal > 0.45f) return 0f to 0f
        }

        val tauFloat = if (bestTau in (minTau + 1) until maxTau) {
            val s0 = cmndf[bestTau - 1]
            val s1 = cmndf[bestTau]
            val s2 = cmndf[bestTau + 1]
            val denom = 2f * (2f * s1 - s2 - s0)
            if (abs(denom) > 1e-6f) bestTau + (s0 - s2) / denom else bestTau.toFloat()
        } else {
            bestTau.toFloat()
        }

        val freq = if (tauFloat > 0f) sampleRate / tauFloat else 0f
        val conf = (1f - cmndf[bestTau]).coerceIn(0f, 1f)
        return freq to conf
    }

    private fun detectPolyphonicFft(
        samples: FloatArray,
        sampleRate: Int,
        options: ConversionOptions
    ): List<MidiNoteEvent> {
        if (samples.size < FRAME_SIZE) return emptyList()

        val hann = FloatArray(FRAME_SIZE) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (FRAME_SIZE - 1)))).toFloat()
        }
        val hopMs = (HOP_SIZE.toDouble() / sampleRate) * 1000.0
        val minMidi = options.minMidiNote.coerceIn(24, 96)
        val maxMidi = options.maxMidiNote.coerceIn(minMidi + 1, 108)
        val binHz = sampleRate.toDouble() / FRAME_SIZE.toDouble()

        val real = FloatArray(FRAME_SIZE)
        val imag = FloatArray(FRAME_SIZE)
        val mag = FloatArray(FRAME_SIZE / 2)

        val energyGate = (0.040f - options.sensitivity * 0.032f).coerceIn(0.004f, 0.045f)
        val salienceGateFactor = (0.58f - options.sensitivity * 0.35f).coerceIn(0.18f, 0.55f)

        data class ActivePitch(
            val startFrame: Int,
            var lastFrame: Int,
            var velSum: Double,
            var confSum: Double,
            var count: Int
        )

        val active = mutableMapOf<Int, ActivePitch>()
        val completed = mutableListOf<MidiNoteEvent>()

        var frameIdx = 0
        var offset = 0
        while (offset + FRAME_SIZE <= samples.size) {
            val rms = computeRms(samples, offset, FRAME_SIZE)
            val detectedPitches = mutableMapOf<Int, Pair<Int, Float>>() // midi -> (velocity, confidence)

            if (rms >= energyGate) {
                for (i in 0 until FRAME_SIZE) {
                    real[i] = samples[offset + i] * hann[i]
                    imag[i] = 0f
                }
                fftRadix2(real, imag)

                var maxMag = 1e-6f
                for (k in 1 until FRAME_SIZE / 2) {
                    val m = hypot(real[k], imag[k])
                    mag[k] = m
                    if (m > maxMag) maxMag = m
                }

                // Compute harmonic salience per MIDI note
                val salience = FloatArray(128)
                var maxSalience = 0f
                for (midi in minMidi..maxMidi) {
                    val f0 = midiToFrequency(midi.toFloat()).toDouble()
                    if (f0 < 40.0 || f0 > sampleRate * 0.42) continue

                    var score = 0f
                    val weights = floatArrayOf(1.0f, 0.52f, 0.30f, 0.16f)
                    for (h in 1..4) {
                        val fh = f0 * h
                        if (fh >= sampleRate * 0.45) break
                        val centerBin = (fh / binHz).roundToInt()
                        var localPeak = 0f
                        for (b in max(1, centerBin - 1)..min(mag.lastIndex, centerBin + 1)) {
                            if (mag[b] > localPeak) localPeak = mag[b]
                        }
                        score += localPeak * weights[h - 1]
                    }
                    salience[midi] = score
                    if (score > maxSalience) maxSalience = score
                }

                if (maxSalience > 0.1f) {
                    val cutoff = maxSalience * salienceGateFactor
                    val candidates = mutableListOf<Pair<Int, Float>>()
                    for (midi in minMidi..maxMidi) {
                        val s = salience[midi]
                        if (s >= cutoff) {
                            val left = if (midi > minMidi) salience[midi - 1] else 0f
                            val right = if (midi < maxMidi) salience[midi + 1] else 0f
                            if (s >= left && s >= right) {
                                candidates.add(midi to s)
                            }
                        }
                    }

                    // Suppress obvious octave/fifth overtone ghosts when fundamental is stronger
                    val sorted = candidates.sortedByDescending { it.second }.take(6)
                    val kept = mutableListOf<Pair<Int, Float>>()
                    for ((m, s) in sorted) {
                        val isOctaveGhost = kept.any { (km, ks) ->
                            (m == km + 12 || m == km + 24) && s < ks * 0.72f
                        }
                        if (!isOctaveGhost) {
                            kept.add(m to s)
                        }
                    }

                    for ((m, s) in kept) {
                        val normConf = (s / maxSalience).coerceIn(0f, 1f)
                        val vel = ((rms * 310f * (0.6f + 0.4f * normConf)).roundToInt()).coerceIn(28, 127)
                        detectedPitches[m] = vel to normConf
                    }
                }
            }

            // Update active note tracks (allow 1-frame dropout tolerance)
            val toClose = mutableListOf<Int>()
            for ((midi, ap) in active) {
                val det = detectedPitches[midi]
                if (det != null) {
                    ap.lastFrame = frameIdx
                    ap.velSum += det.first
                    ap.confSum += det.second
                    ap.count++
                    detectedPitches.remove(midi)
                } else if (frameIdx - ap.lastFrame > 1) {
                    toClose.add(midi)
                }
            }
            for (midi in toClose) {
                val ap = active.remove(midi)!!
                val startMs = (ap.startFrame * hopMs).toLong()
                val durMs = ((ap.lastFrame - ap.startFrame + 1) * hopMs).toLong()
                completed += MidiNoteEvent(
                    id = UUID.randomUUID().toString(),
                    midiNote = midi,
                    startTimeMs = startMs,
                    durationMs = durMs,
                    velocity = (ap.velSum / ap.count).roundToInt().coerceIn(25, 127),
                    confidence = (ap.confSum / ap.count).toFloat().coerceIn(0f, 1f)
                )
            }
            for ((midi, det) in detectedPitches) {
                active[midi] = ActivePitch(
                    startFrame = frameIdx,
                    lastFrame = frameIdx,
                    velSum = det.first.toDouble(),
                    confSum = det.second.toDouble(),
                    count = 1
                )
            }

            offset += HOP_SIZE
            frameIdx++
        }

        for ((midi, ap) in active) {
            val startMs = (ap.startFrame * hopMs).toLong()
            val durMs = ((ap.lastFrame - ap.startFrame + 1) * hopMs).toLong()
            completed += MidiNoteEvent(
                id = UUID.randomUUID().toString(),
                midiNote = midi,
                startTimeMs = startMs,
                durationMs = durMs,
                velocity = (ap.velSum / ap.count).roundToInt().coerceIn(25, 127),
                confidence = (ap.confSum / ap.count).toFloat().coerceIn(0f, 1f)
            )
        }

        return completed
    }

    private fun detectPercussionOnsets(
        samples: FloatArray,
        sampleRate: Int,
        options: ConversionOptions
    ): List<MidiNoteEvent> {
        if (samples.size < FRAME_SIZE) return emptyList()
        val hop = 256
        val hopMs = (hop.toDouble() / sampleRate) * 1000.0
        val real = FloatArray(1024)
        val imag = FloatArray(1024)
        val binHz = sampleRate.toDouble() / 1024.0

        var prevLow = 0f
        var prevMid = 0f
        var prevHigh = 0f
        var lastKickMs = -200L
        var lastSnareMs = -200L
        var lastHatMs = -120L

        val fluxScale = (1.9f - options.sensitivity * 0.95f).coerceIn(1.1f, 2.2f)
        val minEnergy = (0.08f - options.sensitivity * 0.06f).coerceIn(0.015f, 0.09f)
        val notes = mutableListOf<MidiNoteEvent>()

        var frameIdx = 0
        var offset = 0
        while (offset + 1024 <= samples.size) {
            for (i in 0 until 1024) {
                val w = (0.5 * (1.0 - cos(2.0 * PI * i / 1023.0))).toFloat()
                real[i] = samples[offset + i] * w
                imag[i] = 0f
            }
            fftRadix2(real, imag)

            var low = 0f
            var mid = 0f
            var high = 0f
            for (k in 1 until 512) {
                val freq = k * binHz
                val m = hypot(real[k], imag[k])
                when {
                    freq in 38.0..155.0 -> low += m
                    freq in 180.0..1800.0 -> mid += m
                    freq > 3200.0 -> high += m
                }
            }

            val timeMs = (frameIdx * hopMs).toLong()
            if (low > minEnergy * 12f && low > prevLow * fluxScale && timeMs - lastKickMs >= 110L) {
                lastKickMs = timeMs
                notes += MidiNoteEvent(
                    id = UUID.randomUUID().toString(),
                    midiNote = 36, // GM Kick
                    startTimeMs = timeMs,
                    durationMs = 120L,
                    velocity = min(127, (low * 2.4f).roundToInt().coerceIn(50, 127)),
                    channel = 9,
                    confidence = 0.92f,
                    instrumentName = "Drum Kit"
                )
            }
            if (mid > minEnergy * 20f && mid > prevMid * fluxScale && timeMs - lastSnareMs >= 120L) {
                lastSnareMs = timeMs
                notes += MidiNoteEvent(
                    id = UUID.randomUUID().toString(),
                    midiNote = 38, // GM Snare
                    startTimeMs = timeMs,
                    durationMs = 110L,
                    velocity = min(127, (mid * 1.4f).roundToInt().coerceIn(48, 127)),
                    channel = 9,
                    confidence = 0.88f,
                    instrumentName = "Drum Kit"
                )
            }
            if (high > minEnergy * 10f && high > prevHigh * (fluxScale * 0.95f) && timeMs - lastHatMs >= 80L) {
                lastHatMs = timeMs
                notes += MidiNoteEvent(
                    id = UUID.randomUUID().toString(),
                    midiNote = 42, // GM Closed Hi-Hat
                    startTimeMs = timeMs,
                    durationMs = 80L,
                    velocity = min(127, (high * 1.8f).roundToInt().coerceIn(40, 122)),
                    channel = 9,
                    confidence = 0.85f,
                    instrumentName = "Drum Kit"
                )
            }

            prevLow = prevLow * 0.55f + low * 0.45f
            prevMid = prevMid * 0.55f + mid * 0.45f
            prevHigh = prevHigh * 0.55f + high * 0.45f
            offset += hop
            frameIdx++
        }
        return notes
    }

    private fun estimateBpm(samples: FloatArray, sampleRate: Int): Int {
        if (samples.size < sampleRate) return 120
        val hop = 512
        val envSize = samples.size / hop
        if (envSize < 32) return 120

        val env = FloatArray(envSize)
        var prevRms = 0f
        for (i in 0 until envSize) {
            val rms = computeRms(samples, i * hop, hop)
            env[i] = max(0f, rms - prevRms)
            prevRms = rms
        }

        val framesPerSec = sampleRate.toDouble() / hop.toDouble()
        val minLag = (framesPerSec * 60.0 / 180.0).roundToInt().coerceAtLeast(2)
        val maxLag = (framesPerSec * 60.0 / 60.0).roundToInt().coerceAtMost(envSize / 2)
        if (maxLag <= minLag) return 120

        var bestLag = minLag
        var bestCorr = -1f
        for (lag in minLag..maxLag) {
            var corr = 0f
            for (i in 0 until envSize - lag) {
                corr += env[i] * env[i + lag]
            }
            if (corr > bestCorr) {
                bestCorr = corr
                bestLag = lag
            }
        }
        val bpm = ((60.0 * framesPerSec) / bestLag).roundToInt()
        return bpm.coerceIn(60, 180)
    }

    private fun computeRms(samples: FloatArray, offset: Int, len: Int): Float {
        var sum = 0f
        val end = min(samples.size, offset + len)
        for (i in offset until end) {
            val v = samples[i]
            sum += v * v
        }
        return sqrt(sum / max(1, end - offset))
    }

    private fun fftRadix2(real: FloatArray, imag: FloatArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }

        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wlenR = cos(ang).toFloat()
            val wlenI = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var wR = 1f
                var wI = 0f
                val half = len / 2
                for (k in 0 until half) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + half] * wR - imag[i + k + half] * wI
                    val vI = real[i + k + half] * wI + imag[i + k + half] * wR
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + half] = uR - vR
                    imag[i + k + half] = uI - vI
                    val nextWR = wR * wlenR - wI * wlenI
                    wI = wR * wlenI + wI * wlenR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }
    }
}
