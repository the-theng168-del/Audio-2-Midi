package com.example

import com.example.audio.OfflineDspEngine
import com.example.audio.SampleAudioGenerator
import com.example.audio.StandardMidiFile
import com.example.model.ConversionOptions
import com.example.model.ProcessingEngine
import com.example.model.TranscriptionMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Audio2MidiDspTest {

    @Test
    fun offlineDspTranscribesMonophonicMelodyAndEncodesValidMidi() = runTest {
        val clip = SampleAudioGenerator.generateDemoClip("demo_melody")
        val options = ConversionOptions(
            engine = ProcessingEngine.OFFLINE_DSP,
            transcriptionMode = TranscriptionMode.MONOPHONIC
        )
        val result = OfflineDspEngine.transcribeOffline(clip, options)

        assertTrue("Expected detected notes for demo melody", result.notes.isNotEmpty())
        assertTrue("Expected valid BPM", result.bpm in 40..240)

        val midiBytes = StandardMidiFile.writeMidiBytes(result, options)
        assertTrue("Expected valid MThd header", midiBytes.size > 24)
        assertEquals('M'.code.toByte(), midiBytes[0])
        assertEquals('T'.code.toByte(), midiBytes[1])
        assertEquals('h'.code.toByte(), midiBytes[2])
        assertEquals('d'.code.toByte(), midiBytes[3])
    }

    @Test
    fun offlineDspTranscribesPolyphonicChords() = runTest {
        val clip = SampleAudioGenerator.generateDemoClip("demo_chords")
        val options = ConversionOptions(
            engine = ProcessingEngine.OFFLINE_DSP,
            transcriptionMode = TranscriptionMode.POLYPHONIC
        )
        val result = OfflineDspEngine.transcribeOffline(clip, options)

        assertTrue("Expected multiple polyphonic notes", result.notes.size >= 4)
        assertTrue("Expected chord progression detection", result.chordProgression.isNotEmpty())
    }

    @Test
    fun offlineDspTranscribesPercussionGroove() = runTest {
        val clip = SampleAudioGenerator.generateDemoClip("demo_drums")
        val options = ConversionOptions(
            engine = ProcessingEngine.OFFLINE_DSP,
            transcriptionMode = TranscriptionMode.PERCUSSION
        )
        val result = OfflineDspEngine.transcribeOffline(clip, options)

        assertTrue("Expected drum hits detected", result.notes.isNotEmpty())
        assertTrue("All drum notes should be on channel 9", result.notes.all { it.channel == 9 })
    }
}
