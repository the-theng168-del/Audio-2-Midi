package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiAudioTranscriber
import com.example.audio.AudioDecoder
import com.example.audio.LiveMicRecorder
import com.example.audio.LiveMicTelemetry
import com.example.audio.MidiPostProcessor
import com.example.audio.MidiSynthPlayer
import com.example.audio.OfflineDspEngine
import com.example.audio.PlaybackSource
import com.example.audio.SampleAudioGenerator
import com.example.audio.StandardMidiFile
import com.example.data.ConversionRepository
import com.example.data.MidiDatabase
import com.example.data.UserPreferencesRepository
import com.example.model.ConversionOptions
import com.example.model.GmInstrument
import com.example.model.LoadedAudioClip
import com.example.model.MidiNoteEvent
import com.example.model.MidiProjectResult
import com.example.model.MusicalScale
import com.example.model.ProcessingEngine
import com.example.model.QuantizeGrid
import com.example.model.TranscriptionMode
import com.example.model.VelocityCurve
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private const val TAG = "Audio2MidiViewModel"

enum class StudioTab(val label: String) {
    CONVERT("Convert"),
    PIANO_ROLL("Piano Roll"),
    LIBRARY("Library")
}

sealed interface ConversionUiState {
    data object Idle : ConversionUiState
    data class Processing(val stageLabel: String, val progress: Float) : ConversionUiState
    data class Success(val project: MidiProjectResult) : ConversionUiState
    data class Error(val message: String, val canRetryOffline: Boolean = true) : ConversionUiState
}

class Audio2MidiViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Context = application.applicationContext
    private val database = MidiDatabase.getInstance(appContext)
    private val repository = ConversionRepository(database.conversionDao())
    private val prefsRepo = UserPreferencesRepository(appContext)
    private val aiTranscriber = AiAudioTranscriber()

    val synthPlayer = MidiSynthPlayer(viewModelScope)
    val micRecorder = LiveMicRecorder(viewModelScope)

    val savedProjects: StateFlow<List<MidiProjectResult>> = repository.savedProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val offlineModeEnabled: StateFlow<Boolean> = prefsRepo.offlineModeEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isDarkTheme: StateFlow<Boolean> = prefsRepo.darkTheme
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val micTelemetry: StateFlow<LiveMicTelemetry> = micRecorder.telemetry
    val isPlaying: StateFlow<Boolean> = synthPlayer.isPlaying
    val playheadMs: StateFlow<Long> = synthPlayer.playheadMs
    val playbackSource: StateFlow<PlaybackSource> = synthPlayer.activeSource

    private val _selectedTab = MutableStateFlow(StudioTab.CONVERT)
    val selectedTab: StateFlow<StudioTab> = _selectedTab.asStateFlow()

    private val _loadedClip = MutableStateFlow<LoadedAudioClip?>(null)
    val loadedClip: StateFlow<LoadedAudioClip?> = _loadedClip.asStateFlow()

    private val _options = MutableStateFlow(ConversionOptions())
    val options: StateFlow<ConversionOptions> = _options.asStateFlow()

    private val _conversionState = MutableStateFlow<ConversionUiState>(ConversionUiState.Idle)
    val conversionState: StateFlow<ConversionUiState> = _conversionState.asStateFlow()

    private val _activeProject = MutableStateFlow<MidiProjectResult?>(null)
    val activeProject: StateFlow<MidiProjectResult?> = _activeProject.asStateFlow()

    private val _rawPreProcessedNotes = MutableStateFlow<List<MidiNoteEvent>>(emptyList())

    private val _selectedNoteId = MutableStateFlow<String?>(null)
    val selectedNoteId: StateFlow<String?> = _selectedNoteId.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isOnline = MutableStateFlow(checkNetworkOnline())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    init {
        viewModelScope.launch {
            prefsRepo.offlineModeEnabled.collect { isOffline ->
                if (isOffline && _options.value.engine != ProcessingEngine.OFFLINE_DSP) {
                    _options.value = _options.value.copy(engine = ProcessingEngine.OFFLINE_DSP)
                }
            }
        }
        // Load a ready-to-try demo sample on first launch so the studio is immediately alive
        loadDemoSample("demo_chords", silent = true)
    }

    fun selectTab(tab: StudioTab) {
        _selectedTab.value = tab
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun showNotice(message: String) {
        _statusMessage.value = message
    }

    fun refreshNetworkStatus() {
        _isOnline.value = checkNetworkOnline()
    }

    fun toggleOfflineMode(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setOfflineMode(enabled)
            if (enabled) {
                _options.value = _options.value.copy(engine = ProcessingEngine.OFFLINE_DSP)
                _statusMessage.value = "Offline Mode active: processing 100% locally on-device."
            } else {
                _options.value = _options.value.copy(engine = ProcessingEngine.HYBRID_AI)
                _statusMessage.value = "AI Hybrid Mode enabled."
            }
        }
    }

    fun toggleDarkTheme(isDark: Boolean) {
        viewModelScope.launch {
            prefsRepo.setDarkTheme(isDark)
        }
    }

    fun updateOptions(transform: (ConversionOptions) -> ConversionOptions) {
        val updated = transform(_options.value)
        _options.value = updated
        if (updated.engine == ProcessingEngine.OFFLINE_DSP && !offlineModeEnabled.value) {
            viewModelScope.launch { prefsRepo.setOfflineMode(true) }
        } else if (updated.engine != ProcessingEngine.OFFLINE_DSP && offlineModeEnabled.value) {
            viewModelScope.launch { prefsRepo.setOfflineMode(false) }
        }
    }

    fun applyQuickPreset(presetName: String) {
        _options.value = when (presetName) {
            "Piano & Chords" -> _options.value.copy(
                transcriptionMode = TranscriptionMode.POLYPHONIC,
                minMidiNote = 36,
                maxMidiNote = 96,
                quantizeGrid = QuantizeGrid.SIXTEENTH,
                targetInstrument = GmInstrument.ACOUSTIC_GRAND_PIANO,
                removeGhostNotes = true,
                minNoteDurationMs = 80
            )
            "Vocal / Lead" -> _options.value.copy(
                transcriptionMode = TranscriptionMode.MONOPHONIC,
                minMidiNote = 48,
                maxMidiNote = 88,
                quantizeGrid = QuantizeGrid.EIGHTH,
                extractPitchBend = true,
                targetInstrument = GmInstrument.SYNTH_LEAD,
                minNoteDurationMs = 90
            )
            "Bassline" -> _options.value.copy(
                transcriptionMode = TranscriptionMode.MONOPHONIC,
                minMidiNote = 28,
                maxMidiNote = 60,
                quantizeGrid = QuantizeGrid.SIXTEENTH,
                targetInstrument = GmInstrument.ELECTRIC_BASS,
                minNoteDurationMs = 70
            )
            "Drum Beat" -> _options.value.copy(
                transcriptionMode = TranscriptionMode.PERCUSSION,
                quantizeGrid = QuantizeGrid.SIXTEENTH,
                targetInstrument = GmInstrument.DRUM_KIT,
                minNoteDurationMs = 40
            )
            "Raw Human" -> _options.value.copy(
                quantizeGrid = QuantizeGrid.OFF,
                scaleSnap = MusicalScale.CHROMATIC,
                velocityCurve = VelocityCurve.DYNAMIC,
                removeGhostNotes = false,
                minNoteDurationMs = 40
            )
            else -> _options.value
        }
        _statusMessage.value = "Applied preset: $presetName"
    }

    fun importAudioUri(uri: Uri) {
        synthPlayer.stop()
        viewModelScope.launch {
            _conversionState.value = ConversionUiState.Processing("Decoding audio stream...", 0.2f)
            try {
                val clip = AudioDecoder.decodeUri(appContext, uri)
                _loadedClip.value = clip
                _conversionState.value = ConversionUiState.Idle
                _statusMessage.value = "Loaded \"${clip.title}\" (${clip.durationMs / 1000.0}s)"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode audio URI", e)
                _conversionState.value = ConversionUiState.Error(
                    message = e.localizedMessage ?: "Could not decode selected audio file.",
                    canRetryOffline = false
                )
            }
        }
    }

    fun loadDemoSample(presetId: String, silent: Boolean = false) {
        synthPlayer.stop()
        viewModelScope.launch(Dispatchers.Default) {
            val preset = SampleAudioGenerator.presets.find { it.id == presetId }
            val clip = SampleAudioGenerator.generateDemoClip(presetId)
            _loadedClip.value = clip
            if (preset != null) {
                _options.value = _options.value.copy(
                    transcriptionMode = preset.recommendedMode,
                    targetInstrument = when (preset.recommendedMode) {
                        TranscriptionMode.PERCUSSION -> GmInstrument.DRUM_KIT
                        TranscriptionMode.MONOPHONIC -> GmInstrument.SYNTH_LEAD
                        else -> GmInstrument.ELECTRIC_PIANO
                    }
                )
            }
            if (!silent) {
                _statusMessage.value = "Loaded demo: ${clip.title}"
            }
        }
    }

    fun startMicRecording() {
        synthPlayer.stop()
        micRecorder.startRecording { err ->
            _statusMessage.value = err
        }
    }

    fun stopMicRecording() {
        val clip = micRecorder.stopAndBuildClip()
        if (clip != null) {
            _loadedClip.value = clip
            _options.value = _options.value.copy(
                transcriptionMode = TranscriptionMode.MONOPHONIC,
                extractPitchBend = true
            )
            _statusMessage.value = "Recorded ${String.format("%.1f", clip.durationMs / 1000.0)}s from microphone."
        } else {
            _statusMessage.value = "Recording too short. Hold for at least half a second."
        }
    }

    fun convertLoadedAudio(forceOffline: Boolean = false) {
        val clip = _loadedClip.value
        if (clip == null) {
            _statusMessage.value = "Load an audio file, record mic audio, or pick a demo first."
            return
        }
        synthPlayer.stop()
        refreshNetworkStatus()

        val currentOpts = if (forceOffline) {
            _options.value.copy(engine = ProcessingEngine.OFFLINE_DSP)
        } else {
            _options.value
        }

        val effectiveEngine = when {
            forceOffline || offlineModeEnabled.value || currentOpts.engine == ProcessingEngine.OFFLINE_DSP -> ProcessingEngine.OFFLINE_DSP
            !_isOnline.value && currentOpts.engine == ProcessingEngine.HYBRID_AI -> ProcessingEngine.OFFLINE_DSP
            else -> currentOpts.engine
        }

        viewModelScope.launch {
            try {
                val result: MidiProjectResult = when (effectiveEngine) {
                    ProcessingEngine.OFFLINE_DSP -> {
                        _conversionState.value = ConversionUiState.Processing(
                            "Running local YIN + FFT DSP pitch engine...",
                            0.45f
                        )
                        val offlineRes = OfflineDspEngine.transcribeOffline(clip, currentOpts)
                        val noteInfo = if (!offlineModeEnabled.value && !_isOnline.value) {
                            "Network offline — processed locally on-device."
                        } else null
                        if (noteInfo != null) _statusMessage.value = noteInfo
                        offlineRes
                    }

                    ProcessingEngine.HYBRID_AI -> {
                        _conversionState.value = ConversionUiState.Processing(
                            "Phase 1/2: Extracting local DSP pitch & onset anchors...",
                            0.30f
                        )
                        val dspBaseline = OfflineDspEngine.transcribeOffline(clip, currentOpts)

                        _conversionState.value = ConversionUiState.Processing(
                            "Phase 2/2: Refining polyphony & harmony with Gemini AI...",
                            0.72f
                        )
                        aiTranscriber.transcribeWithAi(clip, currentOpts, dspBaseline)
                    }

                    ProcessingEngine.AI_CLOUD -> {
                        if (!_isOnline.value) {
                            throw IllegalStateException("No internet connection. Switch to Offline Local DSP mode to process files without network.")
                        }
                        _conversionState.value = ConversionUiState.Processing(
                            "Transcribing audio directly with Gemini AI...",
                            0.55f
                        )
                        aiTranscriber.transcribeWithAi(clip, currentOpts, dspBaseline = null)
                    }
                }

                _rawPreProcessedNotes.value = result.notes
                _activeProject.value = result
                _selectedNoteId.value = null
                _conversionState.value = ConversionUiState.Success(result)
                repository.saveProject(result)
                _selectedTab.value = StudioTab.PIANO_ROLL
                _statusMessage.value = "Converted ${result.notes.size} MIDI notes in ${result.processingTimeMs}ms"
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI audio transcription timed out", e)
                _conversionState.value = ConversionUiState.Error(
                    message = "AI transcription timed out. Retry or run Offline Local DSP instantly.",
                    canRetryOffline = true
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Audio-to-MIDI conversion failed", e)
                _conversionState.value = ConversionUiState.Error(
                    message = e.localizedMessage ?: "Audio transcription failed.",
                    canRetryOffline = true
                )
            }
        }
    }

    /**
     * Re-applies Quantize, Scale Snap, Transpose, Velocity Curve, and Target Instrument
     * instantaneously in offline memory without re-decoding or calling AI.
     */
    fun reapplyPostProcessingOffline() {
        val current = _activeProject.value ?: return
        val baseNotes = _rawPreProcessedNotes.value.ifEmpty { current.notes }
        val opts = _options.value
        val bpm = if (opts.autoDetectBpm) current.bpm else opts.manualBpm.coerceIn(40, 240)

        viewModelScope.launch(Dispatchers.Default) {
            val processed = MidiPostProcessor.processNotes(baseNotes, bpm, opts)
            val updated = current.copy(
                bpm = bpm,
                detectedKey = processed.detectedKey,
                timeSignature = "${opts.timeSignatureNumerator}/${opts.timeSignatureDenominator}",
                notes = processed.notes,
                chordProgression = processed.chordProgression,
                suggestedInstrument = opts.targetInstrument
            )
            _activeProject.value = updated
            repository.saveProject(updated)
            _statusMessage.value = "Updated ${updated.notes.size} notes (${opts.quantizeGrid.label}, ${opts.scaleSnap.label})"
        }
    }

    fun selectProjectFromLibrary(project: MidiProjectResult) {
        synthPlayer.stop()
        _activeProject.value = project
        _rawPreProcessedNotes.value = project.notes
        _selectedNoteId.value = null
        _options.value = _options.value.copy(
            targetInstrument = project.suggestedInstrument,
            manualBpm = project.bpm
        )
        _selectedTab.value = StudioTab.PIANO_ROLL
    }

    fun deleteProjectFromLibrary(id: String) {
        viewModelScope.launch {
            repository.deleteProject(id)
            if (_activeProject.value?.id == id) {
                _activeProject.value = null
            }
            _statusMessage.value = "Removed project from local library."
        }
    }

    fun selectNote(noteId: String?) {
        _selectedNoteId.value = noteId
        val note = _activeProject.value?.notes?.find { it.id == noteId }
        if (note != null) {
            val instr = if (note.channel == 9) GmInstrument.DRUM_KIT else _options.value.targetInstrument
            synthPlayer.previewSingleNote(note.midiNote, instr)
        }
    }

    fun previewPianoKey(midiNote: Int) {
        val instr = _options.value.targetInstrument
        synthPlayer.previewSingleNote(midiNote, instr)
    }

    fun transposeSelectedNote(semitones: Int) {
        val proj = _activeProject.value ?: return
        val noteId = _selectedNoteId.value ?: return
        val updatedNotes = proj.notes.map { n ->
            if (n.id == noteId) n.copy(midiNote = (n.midiNote + semitones).coerceIn(0, 127)) else n
        }
        val updated = proj.copy(notes = updatedNotes)
        _activeProject.value = updated
        _rawPreProcessedNotes.value = updatedNotes
        viewModelScope.launch { repository.saveProject(updated) }
        updatedNotes.find { it.id == noteId }?.let {
            synthPlayer.previewSingleNote(it.midiNote, _options.value.targetInstrument)
        }
    }

    fun deleteSelectedNote() {
        val proj = _activeProject.value ?: return
        val noteId = _selectedNoteId.value ?: return
        val updatedNotes = proj.notes.filterNot { it.id == noteId }
        val updated = proj.copy(notes = updatedNotes)
        _activeProject.value = updated
        _rawPreProcessedNotes.value = updatedNotes
        _selectedNoteId.value = null
        viewModelScope.launch { repository.saveProject(updated) }
    }

    fun togglePlayMidi() {
        val proj = _activeProject.value ?: return
        if (synthPlayer.isPlaying.value && synthPlayer.activeSource.value == PlaybackSource.MIDI) {
            synthPlayer.stop()
        } else {
            synthPlayer.playMidi(proj, _options.value.targetInstrument)
        }
    }

    fun togglePlayOriginalAudio() {
        val clip = _loadedClip.value ?: return
        if (synthPlayer.isPlaying.value && synthPlayer.activeSource.value == PlaybackSource.ORIGINAL_AUDIO) {
            synthPlayer.stop()
        } else {
            synthPlayer.playOriginalAudio(clip.pcmSamples, clip.sampleRate)
        }
    }

    fun stopPlayback() {
        synthPlayer.stop()
    }

    fun writeMidiToUri(uri: Uri) {
        val proj = _activeProject.value ?: return
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) {
                    StandardMidiFile.writeMidiBytes(proj, _options.value)
                }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: error("Unable to open output destination.")
                }
                _statusMessage.value = "Saved ${proj.title}.mid (${bytes.size} bytes)"
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export .mid", e)
                _statusMessage.value = "Export failed: ${e.localizedMessage}"
            }
        }
    }

    fun buildShareMidiIntent(onReady: (Intent) -> Unit) {
        val proj = _activeProject.value ?: return
        viewModelScope.launch {
            try {
                val shareFile = withContext(Dispatchers.IO) {
                    val dir = File(appContext.cacheDir, "midi_share").apply { mkdirs() }
                    val safeName = proj.title.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "audio2midi" }
                    val file = File(dir, "$safeName.mid")
                    val bytes = StandardMidiFile.writeMidiBytes(proj, _options.value)
                    file.writeBytes(bytes)
                    file
                }
                val contentUri = FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.fileprovider",
                    shareFile
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "audio/midi"
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    putExtra(Intent.EXTRA_SUBJECT, "${proj.title}.mid")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                onReady(Intent.createChooser(shareIntent, "Share MIDI Track"))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to build share intent", e)
                _statusMessage.value = "Share failed: ${e.localizedMessage}"
            }
        }
    }

    fun buildNoteSheetText(): String {
        val proj = _activeProject.value ?: return ""
        val sb = StringBuilder()
        sb.appendLine("${proj.title} | BPM: ${proj.bpm} | Key: ${proj.detectedKey} | Time: ${proj.timeSignature}")
        if (proj.chordProgression.isNotEmpty()) {
            sb.appendLine("Chords: ${proj.chordProgression.joinToString(" -> ")}")
        }
        sb.appendLine("---")
        proj.notes.forEach { n ->
            sb.appendLine("${com.example.model.midiNoteToName(n.midiNote)} (MIDI ${n.midiNote}) | start=${n.startTimeMs}ms | dur=${n.durationMs}ms | vel=${n.velocity}")
        }
        return sb.toString()
    }

    private fun checkNetworkOnline(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun onCleared() {
        super.onCleared()
        synthPlayer.stop()
        micRecorder.stopAndBuildClip()
    }
}
