package com.example.audio

import com.example.model.ConversionOptions
import com.example.model.MidiProjectResult
import java.io.ByteArrayOutputStream
import kotlin.math.roundToLong

/**
 * Encodes a [MidiProjectResult] into a valid Standard MIDI File (.mid SMF Format 0).
 */
object StandardMidiFile {

    private const val TICKS_PER_QUARTER = 480

    private data class RawMidiEvent(
        val tick: Long,
        val priority: Int,
        val bytes: ByteArray
    )

    fun writeMidiBytes(project: MidiProjectResult, options: ConversionOptions): ByteArray {
        val bpm = project.bpm.coerceIn(30, 300)
        val mpqn = (60_000_000L / bpm).toInt() // microseconds per quarter note
        val msPerTick = (60_000.0 / bpm.toDouble()) / TICKS_PER_QUARTER.toDouble()

        val events = mutableListOf<RawMidiEvent>()

        // 1. Track Name meta-event (FF 03)
        val titleBytes = project.title.take(64).toByteArray(Charsets.UTF_8)
        events += RawMidiEvent(
            tick = 0L,
            priority = 0,
            bytes = byteArrayOf(0xFF.toByte(), 0x03, titleBytes.size.toByte()) + titleBytes
        )

        // 2. Time Signature meta-event (FF 58 04 nn dd cc bb)
        val denomPow = when (options.timeSignatureDenominator) {
            2 -> 1
            8 -> 3
            16 -> 4
            else -> 2
        }
        events += RawMidiEvent(
            tick = 0L,
            priority = 1,
            bytes = byteArrayOf(
                0xFF.toByte(),
                0x58,
                0x04,
                options.timeSignatureNumerator.coerceIn(1, 12).toByte(),
                denomPow.toByte(),
                24,
                8
            )
        )

        // 3. Tempo meta-event (FF 51 03 tt tt tt)
        events += RawMidiEvent(
            tick = 0L,
            priority = 2,
            bytes = byteArrayOf(
                0xFF.toByte(),
                0x51,
                0x03,
                ((mpqn shr 16) and 0xFF).toByte(),
                ((mpqn shr 8) and 0xFF).toByte(),
                (mpqn and 0xFF).toByte()
            )
        )

        // 4. Program Change per used melodic channel
        val usedChannels = project.notes.map { it.channel.coerceIn(0, 15) }.toSet().ifEmpty { setOf(0) }
        for (ch in usedChannels) {
            if (ch != 9) {
                val program = options.targetInstrument.program.coerceIn(0, 127)
                events += RawMidiEvent(
                    tick = 0L,
                    priority = 3,
                    bytes = byteArrayOf((0xC0 or ch).toByte(), program.toByte())
                )
            }
        }

        // 5. Note On / Note Off + optional Pitch Bend
        for (note in project.notes) {
            val ch = note.channel.coerceIn(0, 15)
            val pitch = note.midiNote.coerceIn(0, 127)
            val vel = note.velocity.coerceIn(1, 127)
            val startTick = (note.startTimeMs / msPerTick).roundToLong().coerceAtLeast(0L)
            val durTicks = (note.durationMs / msPerTick).roundToLong().coerceAtLeast(15L)
            val endTick = startTick + durTicks

            if (note.pitchBendCents != 0 && ch != 9) {
                // Standard +-200 cents bend range -> 14-bit value centered at 8192
                val bendValue = (8192 + (note.pitchBendCents / 200.0 * 8192.0)).toInt().coerceIn(0, 16383)
                val lsb = (bendValue and 0x7F).toByte()
                val msb = ((bendValue shr 7) and 0x7F).toByte()
                events += RawMidiEvent(
                    tick = startTick,
                    priority = 4,
                    bytes = byteArrayOf((0xE0 or ch).toByte(), lsb, msb)
                )
            }

            events += RawMidiEvent(
                tick = startTick,
                priority = 5,
                bytes = byteArrayOf((0x90 or ch).toByte(), pitch.toByte(), vel.toByte())
            )
            events += RawMidiEvent(
                tick = endTick,
                priority = 3,
                bytes = byteArrayOf((0x80 or ch).toByte(), pitch.toByte(), 0x00)
            )
        }

        events.sortWith(compareBy<RawMidiEvent> { it.tick }.thenBy { it.priority })

        // Encode track body
        val trackOut = ByteArrayOutputStream()
        var lastTick = 0L
        for (ev in events) {
            val delta = (ev.tick - lastTick).coerceAtLeast(0L)
            writeVlq(trackOut, delta)
            trackOut.write(ev.bytes)
            lastTick = ev.tick
        }
        // End of Track meta-event
        writeVlq(trackOut, 0L)
        trackOut.write(byteArrayOf(0xFF.toByte(), 0x2F, 0x00))

        val trackBytes = trackOut.toByteArray()
        val midiOut = ByteArrayOutputStream()

        // MThd Header: Format 0, 1 track, TICKS_PER_QUARTER
        midiOut.write("MThd".toByteArray(Charsets.US_ASCII))
        writeInt32(midiOut, 6)
        writeInt16(midiOut, 0)
        writeInt16(midiOut, 1)
        writeInt16(midiOut, TICKS_PER_QUARTER)

        // MTrk Chunk
        midiOut.write("MTrk".toByteArray(Charsets.US_ASCII))
        writeInt32(midiOut, trackBytes.size)
        midiOut.write(trackBytes)

        return midiOut.toByteArray()
    }

    private fun writeVlq(out: ByteArrayOutputStream, value: Long) {
        var v = value
        var buffer = (v and 0x7FL).toInt()
        v = v shr 7
        val bytes = mutableListOf<Int>()
        bytes.add(buffer)
        while (v > 0L) {
            buffer = ((v and 0x7FL) or 0x80L).toInt()
            bytes.add(buffer)
            v = v shr 7
        }
        for (i in bytes.lastIndex downTo 0) {
            out.write(bytes[i])
        }
    }

    private fun writeInt32(out: ByteArrayOutputStream, v: Int) {
        out.write((v shr 24) and 0xFF)
        out.write((v shr 16) and 0xFF)
        out.write((v shr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeInt16(out: ByteArrayOutputStream, v: Int) {
        out.write((v shr 8) and 0xFF)
        out.write(v and 0xFF)
    }
}
