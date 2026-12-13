package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.audio.LiveMicTelemetry
import com.example.audio.PlaybackSource
import com.example.audio.SampleAudioGenerator
import com.example.model.AudioSourceType
import com.example.model.ConversionOptions
import com.example.model.LoadedAudioClip
import com.example.model.ProcessingEngine
import com.example.ui.components.ConversionOptionsPanel
import com.example.ui.components.WaveformPreviewStrip
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MintSignal
import com.example.ui.theme.WarmAmber
import com.example.viewmodel.ConversionUiState

@Composable
fun ConvertScreen(
    loadedClip: LoadedAudioClip?,
    options: ConversionOptions,
    conversionState: ConversionUiState,
    micTelemetry: LiveMicTelemetry,
    isPlaying: Boolean,
    playheadMs: Long,
    playbackSource: PlaybackSource,
    offlineModeEnabled: Boolean,
    isOnline: Boolean,
    onImportAudioUri: (android.net.Uri) -> Unit,
    onLoadDemoSample: (String) -> Unit,
    onStartMic: () -> Unit,
    onStopMic: () -> Unit,
    onTogglePlayOriginal: () -> Unit,
    onUpdateOptions: ((ConversionOptions) -> ConversionOptions) -> Unit,
    onApplyPreset: (String) -> Unit,
    onConvert: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showDemoDrawer by remember { mutableStateOf(false) }
    var micPermissionDeniedNotice by remember { mutableStateOf(false) }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportAudioUri(uri)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micPermissionDeniedNotice = false
            onStartMic()
        } else {
            micPermissionDeniedNotice = true
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Studio Hero Banner & Input Sources
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_studio_banner_1797193367706),
                        contentDescription = "Audio2Midi Studio Waveform Artwork",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0x660A0D14),
                                        Color(0xEE0A0D14)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = Color(0xCC121722),
                                shape = CircleShape,
                                border = BorderStroke(1.dp, if (offlineModeEnabled || !isOnline) WarmAmber else MintSignal)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (offlineModeEnabled || !isOnline) WarmAmber else MintSignal)
                                    )
                                    Text(
                                        text = when {
                                            offlineModeEnabled -> "OFFLINE LOCAL DSP"
                                            !isOnline -> "NO NETWORK • LOCAL DSP"
                                            else -> "GEMINI AI + DSP READY"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White
                                    )
                                }
                            }
                        }

                        Column {
                            Text(
                                text = "Audio to MIDI Studio",
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White
                            )
                            Text(
                                text = "Import any audio, record live, or test studio demos — with AI refinement & full offline DSP.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD0DAEE)
                            )
                        }
                    }
                }
            }
        }

        // 2. Three Input Source Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        audioPickerLauncher.launch(arrayOf("audio/*", "video/mp4", "application/ogg"))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("pick_audio_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Rounded.AudioFile, contentDescription = "Pick Audio File", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pick File", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                FilledTonalButton(
                    onClick = {
                        if (micTelemetry.isRecording) {
                            onStopMic()
                        } else {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                onStartMic()
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (micTelemetry.isRecording) CoralAlert.copy(alpha = 0.25f) else MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = if (micTelemetry.isRecording) CoralAlert else MaterialTheme.colorScheme.secondary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("record_mic_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(
                        imageVector = if (micTelemetry.isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (micTelemetry.isRecording) "Stop Recording" else "Record Microphone",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (micTelemetry.isRecording) "Stop" else "Mic", maxLines = 1)
                }

                FilledTonalButton(
                    onClick = { showDemoDrawer = !showDemoDrawer },
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("demo_samples_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Rounded.LibraryMusic, contentDescription = "Demo Samples", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Demos", maxLines = 1)
                }
            }
        }

        // Mic Permission Notice
        if (micPermissionDeniedNotice) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)),
                    border = BorderStroke(1.dp, CoralAlert)
                ) {
                    Text(
                        text = "Microphone permission is required for live recording. You can still pick local audio files or test built-in demos without permissions.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        // Live Microphone Telemetry Card
        if (micTelemetry.isRecording) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.5.dp, CoralAlert)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(CoralAlert))
                                Text("Listening Live...", style = MaterialTheme.typography.titleSmall, color = CoralAlert)
                            }
                            Text(
                                text = String.format("%.1fs", micTelemetry.elapsedMs / 1000.0),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        LinearProgressIndicator(
                            progress = { micTelemetry.rmsLevel },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape),
                            color = ElectricCyan
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Live Pitch: ${micTelemetry.liveNoteLabel}",
                                style = MaterialTheme.typography.labelLarge,
                                color = ElectricCyan
                            )
                            Text(
                                text = if (micTelemetry.liveFreqHz > 0f) "${micTelemetry.liveFreqHz.toInt()} Hz" else "-- Hz",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Built-in Demo Samples Picker
        item {
            AnimatedVisibility(visible = showDemoDrawer) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Built-In Offline Studio Samples", style = MaterialTheme.typography.titleSmall)
                        SampleAudioGenerator.presets.forEach { preset ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onLoadDemoSample(preset.id)
                                        showDemoDrawer = false
                                    }
                                    .testTag("demo_preset_${preset.id}"),
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(preset.title, style = MaterialTheme.typography.titleSmall)
                                        Text(preset.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Loaded Audio Waveform Preview Card
        item {
            if (loadedClip != null) {
                val isPlayingOriginal = isPlaying && playbackSource == PlaybackSource.ORIGINAL_AUDIO
                val fraction = if (isPlayingOriginal && loadedClip.durationMs > 0) {
                    (playheadMs.toFloat() / loadedClip.durationMs).coerceIn(0f, 1f)
                } else 0f

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val badge = when (loadedClip.sourceType) {
                                    AudioSourceType.FILE -> "AUDIO FILE"
                                    AudioSourceType.MICROPHONE -> "MIC RECORDING"
                                    AudioSourceType.DEMO_SAMPLE -> "DEMO SAMPLE"
                                }
                                Text(badge, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = loadedClip.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${String.format("%.1f", loadedClip.durationMs / 1000.0)}s • ${loadedClip.sampleRate} Hz Mono PCM",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = onTogglePlayOriginal,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .testTag("play_source_audio_button")
                            ) {
                                Icon(
                                    imageVector = if (isPlayingOriginal) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlayingOriginal) "Stop Source Audio" else "Play Source Audio",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        WaveformPreviewStrip(
                            peaks = loadedClip.waveformPeaks,
                            playheadFraction = fraction,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                        )
                    }
                }
            }
        }

        // 4. Conversion Progress / Error Banner
        item {
            when (conversionState) {
                is ConversionUiState.Processing -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(conversionState.stageLabel, style = MaterialTheme.typography.titleSmall)
                            }
                            LinearProgressIndicator(
                                progress = { conversionState.progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                            )
                        }
                    }
                }

                is ConversionUiState.Error -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)),
                        border = BorderStroke(1.dp, CoralAlert)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = CoralAlert)
                                Text("Conversion Notice", style = MaterialTheme.typography.titleSmall, color = CoralAlert)
                            }
                            Text(conversionState.message, style = MaterialTheme.typography.bodySmall)
                            if (conversionState.canRetryOffline) {
                                OutlinedButton(
                                    onClick = { onConvert(true) },
                                    modifier = Modifier.testTag("fallback_offline_button")
                                ) {
                                    Icon(Icons.Rounded.WifiOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Process Locally with Offline DSP")
                                }
                            }
                        }
                    }
                }

                else -> Unit
            }
        }

        // 5. All Conversion Options Panel
        item {
            ConversionOptionsPanel(
                options = options,
                offlineModeEnabled = offlineModeEnabled,
                onUpdateOptions = onUpdateOptions,
                onApplyPreset = onApplyPreset
            )
        }

        // 6. Primary Convert CTA
        item {
            val isBusy = conversionState is ConversionUiState.Processing
            val effectiveOffline = offlineModeEnabled || options.engine == ProcessingEngine.OFFLINE_DSP
            Button(
                onClick = { onConvert(false) },
                enabled = !isBusy && loadedClip != null && !micTelemetry.isRecording,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .testTag("convert_to_midi_button"),
                shape = MaterialTheme.shapes.large
            ) {
                Icon(
                    imageVector = if (effectiveOffline) Icons.Rounded.WifiOff else Icons.Rounded.AutoAwesome,
                    contentDescription = null
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = when {
                        isBusy -> "Converting Audio..."
                        effectiveOffline -> "Convert Offline (Local DSP)"
                        options.engine == ProcessingEngine.HYBRID_AI -> "Convert with Hybrid AI + DSP"
                        else -> "Convert with Gemini AI"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
