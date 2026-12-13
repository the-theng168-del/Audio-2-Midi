package com.example.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.AudioSourceType
import com.example.model.LoadedAudioClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object AudioDecoder {

    const val TARGET_SAMPLE_RATE = 22050
    private const val MAX_DECODE_SECONDS = 90 // Cap at 90s for fast responsive mobile processing

    suspend fun decodeUri(context: Context, uri: Uri): LoadedAudioClip = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(context, uri) ?: "Imported Audio"
        val mimeType = context.contentResolver.getType(uri) ?: "audio/wav"

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    trackFormat = fmt
                    break
                }
            }
            require(audioTrackIndex >= 0 && trackFormat != null) {
                "No audio track found in the selected file."
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)!!
            val codec = MediaCodec.createDecoderByType(mime)

            val rawMonoSamples = ArrayList<Float>(TARGET_SAMPLE_RATE * 10)
            var sourceSampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            var channelCount = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1
            var pcmEncoding = android.media.AudioFormat.ENCODING_PCM_16BIT

            try {
                codec.configure(trackFormat, null, null, 0)
                codec.start()

                val bufferInfo = MediaCodec.BufferInfo()
                var isInputEos = false
                var isOutputEos = false
                val maxSourceSamples = sourceSampleRate * MAX_DECODE_SECONDS

                while (!isOutputEos && rawMonoSamples.size < maxSourceSamples) {
                    if (!isInputEos) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inputBuf = codec.getInputBuffer(inIdx)
                            if (inputBuf != null) {
                                val sampleSize = extractor.readSampleData(inputBuf, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(
                                        inIdx, 0, 0, 0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    isInputEos = true
                                } else {
                                    val pts = extractor.sampleTime
                                    codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = codec.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sourceSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                appendPcmToMono(outBuf, channelCount, pcmEncoding, rawMonoSamples)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                isOutputEos = true
                            }
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }

            require(rawMonoSamples.isNotEmpty()) {
                "Decoded audio was empty or unsupported."
            }

            val floatRaw = FloatArray(rawMonoSamples.size) { rawMonoSamples[it] }
            val resampled = resampleLinear(floatRaw, sourceSampleRate, TARGET_SAMPLE_RATE)
            val durationMs = ((resampled.size.toDouble() / TARGET_SAMPLE_RATE) * 1000.0).toLong()
            val peaks = computeWaveformPeaks(resampled, 120)

            LoadedAudioClip(
                id = UUID.randomUUID().toString(),
                title = displayName.substringBeforeLast('.'),
                sourceType = AudioSourceType.FILE,
                sampleRate = TARGET_SAMPLE_RATE,
                pcmSamples = resampled,
                durationMs = durationMs,
                waveformPeaks = peaks,
                originalMimeType = mimeType
            )
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun appendPcmToMono(
        buffer: ByteBuffer,
        channels: Int,
        pcmEncoding: Int,
        out: MutableList<Float>
    ) {
        val ch = max(1, channels)
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        if (pcmEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT) {
            val fb = buffer.asFloatBuffer()
            val totalFrames = fb.remaining() / ch
            for (f in 0 until totalFrames) {
                var sum = 0f
                for (c in 0 until ch) {
                    sum += fb.get()
                }
                out.add((sum / ch).coerceIn(-1f, 1f))
            }
        } else {
            val sb = buffer.asShortBuffer()
            val totalFrames = sb.remaining() / ch
            for (f in 0 until totalFrames) {
                var sum = 0f
                for (c in 0 until ch) {
                    sum += sb.get() / 32768f
                }
                out.add((sum / ch).coerceIn(-1f, 1f))
            }
        }
    }

    fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (input.isEmpty() || srcRate == dstRate || srcRate <= 0) return input
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val outLen = max(1, (input.size / ratio).toInt())
        val out = FloatArray(outLen)
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, input.lastIndex)
            val idx1 = (idx0 + 1).coerceIn(0, input.lastIndex)
            val frac = (srcPos - idx0).toFloat()
            out[i] = input[idx0] * (1f - frac) + input[idx1] * frac
        }
        return out
    }

    fun computeWaveformPeaks(samples: FloatArray, targetBins: Int = 120): List<Float> {
        if (samples.isEmpty()) return List(targetBins) { 0.05f }
        val bins = max(16, targetBins)
        val step = max(1, samples.size / bins)
        val peaks = ArrayList<Float>(bins)
        var maxPeak = 0.001f
        for (b in 0 until bins) {
            val start = b * step
            val end = min(samples.size, start + step)
            var p = 0f
            for (i in start until end) {
                val v = abs(samples[i])
                if (v > p) p = v
            }
            if (p > maxPeak) maxPeak = p
            peaks.add(p)
        }
        return peaks.map { (it / maxPeak).coerceIn(0.04f, 1f) }
    }

    /**
     * Encodes mono PCM samples to a compact 16-bit WAV ByteArray (capped under ~12 MB for Gemini inlineData).
     */
    fun encodeMonoWavBytes(
        samples: FloatArray,
        sampleRate: Int = TARGET_SAMPLE_RATE,
        maxSeconds: Int = 60
    ): ByteArray {
        val maxSamples = min(samples.size, sampleRate * maxSeconds)
        val dataSize = maxSamples * 2
        val totalSize = 36 + dataSize
        val out = ByteArrayOutputStream(44 + dataSize)

        fun writeStr(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun writeIntLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }

        writeStr("RIFF")
        writeIntLE(totalSize)
        writeStr("WAVE")
        writeStr("fmt ")
        writeIntLE(16) // PCM chunk size
        writeShortLE(1) // PCM format
        writeShortLE(1) // Mono
        writeIntLE(sampleRate)
        writeIntLE(sampleRate * 2) // Byte rate
        writeShortLE(2) // Block align
        writeShortLE(16) // Bits per sample
        writeStr("data")
        writeIntLE(dataSize)

        for (i in 0 until maxSamples) {
            val s = (samples[i].coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767)
            out.write(s and 0xFF)
            out.write((s shr 8) and 0xFF)
        }
        return out.toByteArray()
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
        }.getOrNull()
    }
}
