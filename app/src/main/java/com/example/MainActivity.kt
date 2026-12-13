package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Piano
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Piano
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.ui.screens.ConvertScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.PianoRollScreen
import com.example.ui.theme.Audio2MidiTheme
import com.example.ui.theme.MintSignal
import com.example.ui.theme.WarmAmber
import com.example.viewmodel.Audio2MidiViewModel
import com.example.viewmodel.StudioTab

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before rendering UI or creating ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            val viewModel: Audio2MidiViewModel = viewModel()
            val isDark by viewModel.isDarkTheme.collectAsStateWithLifecycle()

            Audio2MidiTheme(darkTheme = isDark) {
                Audio2MidiApp(viewModel = viewModel, isDark = isDark)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Audio2MidiApp(
    viewModel: Audio2MidiViewModel,
    isDark: Boolean
) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val loadedClip by viewModel.loadedClip.collectAsStateWithLifecycle()
    val options by viewModel.options.collectAsStateWithLifecycle()
    val conversionState by viewModel.conversionState.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val savedProjects by viewModel.savedProjects.collectAsStateWithLifecycle()
    val offlineModeEnabled by viewModel.offlineModeEnabled.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val micTelemetry by viewModel.micTelemetry.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val playheadMs by viewModel.playheadMs.collectAsStateWithLifecycle()
    val playbackSource by viewModel.playbackSource.collectAsStateWithLifecycle()
    val selectedNoteId by viewModel.selectedNoteId.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    if (selectedTab != StudioTab.CONVERT) {
        BackHandler {
            viewModel.selectTab(StudioTab.CONVERT)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 680.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Audio2Midi", style = MaterialTheme.typography.headlineSmall)
                        }
                    },
                    actions = {
                        // Quick Offline / AI Mode Pill Toggle
                        Surface(
                            shape = CircleShape,
                            color = if (offlineModeEnabled) {
                                WarmAmber.copy(alpha = 0.16f)
                            } else {
                                MintSignal.copy(alpha = 0.14f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (offlineModeEnabled) WarmAmber else MintSignal
                            ),
                            modifier = Modifier
                                .clickable { viewModel.toggleOfflineMode(!offlineModeEnabled) }
                                .testTag("offline_mode_toggle")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (offlineModeEnabled) Icons.Rounded.WifiOff else Icons.Rounded.AutoAwesome,
                                    contentDescription = if (offlineModeEnabled) "Offline Mode Active" else "AI Mode Active",
                                    tint = if (offlineModeEnabled) WarmAmber else MintSignal,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (offlineModeEnabled) "Offline" else "AI + DSP",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (offlineModeEnabled) WarmAmber else MintSignal
                                )
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            onClick = { viewModel.toggleDarkTheme(!isDark) },
                            modifier = Modifier.size(48.dp).testTag("theme_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = if (isDark) "Switch to Light Theme" else "Switch to Dark Theme"
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        StudioTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            val icon = when (tab) {
                                StudioTab.CONVERT -> if (selected) Icons.Rounded.GraphicEq else Icons.Outlined.GraphicEq
                                StudioTab.PIANO_ROLL -> if (selected) Icons.Rounded.Piano else Icons.Outlined.Piano
                                StudioTab.LIBRARY -> if (selected) Icons.Rounded.FolderOpen else Icons.Outlined.FolderOpen
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { Icon(icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        StudioTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            val icon = when (tab) {
                                StudioTab.CONVERT -> if (selected) Icons.Rounded.GraphicEq else Icons.Outlined.GraphicEq
                                StudioTab.PIANO_ROLL -> if (selected) Icons.Rounded.Piano else Icons.Outlined.Piano
                                StudioTab.LIBRARY -> if (selected) Icons.Rounded.FolderOpen else Icons.Outlined.FolderOpen
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { Icon(icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                    ) {
                        when (selectedTab) {
                            StudioTab.CONVERT -> ConvertScreen(
                                loadedClip = loadedClip,
                                options = options,
                                conversionState = conversionState,
                                micTelemetry = micTelemetry,
                                isPlaying = isPlaying,
                                playheadMs = playheadMs,
                                playbackSource = playbackSource,
                                offlineModeEnabled = offlineModeEnabled,
                                isOnline = isOnline,
                                onImportAudioUri = viewModel::importAudioUri,
                                onLoadDemoSample = { id -> viewModel.loadDemoSample(id) },
                                onStartMic = viewModel::startMicRecording,
                                onStopMic = viewModel::stopMicRecording,
                                onTogglePlayOriginal = viewModel::togglePlayOriginalAudio,
                                onUpdateOptions = viewModel::updateOptions,
                                onApplyPreset = viewModel::applyQuickPreset,
                                onConvert = viewModel::convertLoadedAudio
                            )

                            StudioTab.PIANO_ROLL -> PianoRollScreen(
                                project = activeProject,
                                loadedClip = loadedClip,
                                options = options,
                                isPlaying = isPlaying,
                                playheadMs = playheadMs,
                                playbackSource = playbackSource,
                                selectedNoteId = selectedNoteId,
                                onTogglePlayMidi = viewModel::togglePlayMidi,
                                onTogglePlayOriginal = viewModel::togglePlayOriginalAudio,
                                onStopPlayback = viewModel::stopPlayback,
                                onSelectNote = viewModel::selectNote,
                                onPreviewKey = viewModel::previewPianoKey,
                                onTransposeSelectedNote = viewModel::transposeSelectedNote,
                                onDeleteSelectedNote = viewModel::deleteSelectedNote,
                                onUpdateOptions = viewModel::updateOptions,
                                onReapplyOffline = viewModel::reapplyPostProcessingOffline,
                                onExportMidiUri = viewModel::writeMidiToUri,
                                onShareMidi = viewModel::buildShareMidiIntent,
                                onBuildNoteSheet = viewModel::buildNoteSheetText,
                                onGoToConvert = { viewModel.selectTab(StudioTab.CONVERT) },
                                onCopiedNotice = viewModel::showNotice
                            )

                            StudioTab.LIBRARY -> LibraryScreen(
                                projects = savedProjects,
                                onOpenProject = viewModel::selectProjectFromLibrary,
                                onDeleteProject = viewModel::deleteProjectFromLibrary,
                                onGoToConvert = { viewModel.selectTab(StudioTab.CONVERT) }
                            )
                        }
                    }
                }
            }
        }
    }
}
