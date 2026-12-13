package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.example.model.AudioSourceType
import com.example.model.LoadedAudioClip
import com.example.model.midiNoteToName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.sqrt

data class LiveMicTelemetry(
    val isRecording: Boolean = false,
    val elapsedMs: Long = 0L,
    val rmsLevel: Float = 0f,
    val liveNoteLabel: String = "--",
    val liveFreqHz: Float = 0f
)

class LiveMicRecorder(private val scope: CoroutineScope) {

    private val sampleRate = AudioDecoder.TARGET_SAMPLE_RATE
    private var recordJob: Job? = null
    private val recordedSamples = ArrayList<Float>(sampleRate * 15)

    private val _telemetry = MutableStateFlow(LiveMicTelemetry())
    val telemetry: StateFlow<LiveMicTelemetry> = _telemetry.asStateFlow()

    @SuppressLint("MissingPermission")
    fun startRecording(onError: (String) -> Unit) {
        if (recordJob?.isActive == true) return
        recordedSamples.clear()

        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val audioRecord = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (e: Exception) {
            onError(e.localizedMessage ?: "Unable to initialize microphone.")
            return
        }

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            onError("Microphone hardware is unavailable.")
            return
        }

        recordJob = scope.launch(Dispatchers.IO) {
            val shortBuf = ShortArray(2048)
            val floatFrame = FloatArray(2048)
            val startWall = System.currentTimeMillis()
            _telemetry.value = LiveMicTelemetry(isRecording = true)

            try {
                audioRecord.startRecording()
                while (isActive && recordedSamples.size < sampleRate * 60) {
                    val read = audioRecord.read(shortBuf, 0, shortBuf.size)
                    if (read > 0) {
                        var sumSq = 0f
                        for (i in 0 until read) {
                            val f = (shortBuf[i] / 32768f).coerceIn(-1f, 1f)
                            floatFrame[i] = f
                            sumSq += f * f
                            synchronized(recordedSamples) {
                                recordedSamples.add(f)
                            }
                        }
                        val rms = sqrt(sumSq / read).coerceIn(0f, 1f)
                        val pitch = if (read >= 1024) {
                            OfflineDspEngine.detectLivePitch(floatFrame.copyOf(read), sampleRate)
                        } else null

                        _telemetry.value = LiveMicTelemetry(
                            isRecording = true,
                            elapsedMs = System.currentTimeMillis() - startWall,
                            rmsLevel = (rms * 3.5f).coerceIn(0f, 1f),
                            liveNoteLabel = pitch?.let { midiNoteToName(it.first) } ?: "--",
                            liveFreqHz = pitch?.second ?: 0f
                        )
                    }
                }
            } catch (e: Exception) {
                onError(e.localizedMessage ?: "Microphone recording failed.")
            } finally {
                runCatching { audioRecord.stop() }
                runCatching { audioRecord.release() }
                _telemetry.value = _telemetry.value.copy(isRecording = false, rmsLevel = 0f)
            }
        }
    }

    fun stopAndBuildClip(): LoadedAudioClip? {
        recordJob?.cancel()
        recordJob = null
        val samples = synchronized(recordedSamples) {
            if (recordedSamples.size < sampleRate / 4) return null
            FloatArray(recordedSamples.size) { recordedSamples[it] }
        }
        _telemetry.value = LiveMicTelemetry()
        val durationMs = ((samples.size.toDouble() / sampleRate) * 1000.0).toLong()
        return LoadedAudioClip(
            id = UUID.randomUUID().toString(),
            title = "Mic Recording",
            sourceType = AudioSourceType.MICROPHONE,
            sampleRate = sampleRate,
            pcmSamples = samples,
            durationMs = durationMs,
            waveformPeaks = AudioDecoder.computeWaveformPeaks(samples, 120),
            originalMimeType = "audio/wav"
        )
    }
}
