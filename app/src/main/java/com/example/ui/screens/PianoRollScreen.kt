package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Piano
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.audio.PlaybackSource
import com.example.model.ConversionOptions
import com.example.model.GmInstrument
import com.example.model.LoadedAudioClip
import com.example.model.MidiProjectResult
import com.example.model.ProcessingEngine
import com.example.model.QuantizeGrid
import com.example.model.drumNoteLabel
import com.example.model.midiNoteToName
import com.example.ui.components.InteractivePianoRoll
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MintSignal
import com.example.ui.theme.WarmAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PianoRollScreen(
    project: MidiProjectResult?,
    loadedClip: LoadedAudioClip?,
    options: ConversionOptions,
    isPlaying: Boolean,
    playheadMs: Long,
    playbackSource: PlaybackSource,
    selectedNoteId: String?,
    onTogglePlayMidi: () -> Unit,
    onTogglePlayOriginal: () -> Unit,
    onStopPlayback: () -> Unit,
    onSelectNote: (String?) -> Unit,
    onPreviewKey: (Int) -> Unit,
    onTransposeSelectedNote: (Int) -> Unit,
    onDeleteSelectedNote: () -> Unit,
    onUpdateOptions: ((ConversionOptions) -> ConversionOptions) -> Unit,
    onReapplyOffline: () -> Unit,
    onExportMidiUri: (android.net.Uri) -> Unit,
    onShareMidi: ((Intent) -> Unit) -> Unit,
    onBuildNoteSheet: () -> String,
    onGoToConvert: () -> Unit,
    onCopiedNotice: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var zoomScale by remember { mutableFloatStateOf(1.2f) }
    var instrumentMenuExpanded by remember { mutableStateOf(false) }

    val saveMidiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/midi")
    ) { uri ->
        if (uri != null) onExportMidiUri(uri)
    }

    if (project == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Piano,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Text("Piano Roll Studio is Empty", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Load an audio file, record live microphone audio, or pick a demo in the Convert tab to inspect and edit its MIDI notes here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onGoToConvert,
                        modifier = Modifier.testTag("empty_go_convert_button")
                    ) {
                        Text("Go to Convert Studio")
                    }
                }
            }
        }
        return
    }

    val selectedNote = remember(project.notes, selectedNoteId) {
        project.notes.find { it.id == selectedNoteId }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Metadata & AI Insights Summary Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(project.title, style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "${project.notes.size} notes • ${String.format("%.1f", project.durationMs / 1000.0)}s",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val engineColor = when (project.engineUsed) {
                            ProcessingEngine.HYBRID_AI -> ElectricCyan
                            ProcessingEngine.AI_CLOUD -> MintSignal
                            ProcessingEngine.OFFLINE_DSP -> WarmAmber
                        }
                        Surface(
                            color = engineColor.copy(alpha = 0.16f),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, engineColor)
                        ) {
                            Text(
                                text = project.engineUsed.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = engineColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    // Key, BPM, Time Sig chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatPill("BPM", "${project.bpm}", ElectricCyan)
                        StatPill("KEY", project.detectedKey, WarmAmber)
                        StatPill("TIME", project.timeSignature, MintSignal)
                        if (project.chordProgression.isNotEmpty()) {
                            StatPill("CHORDS", project.chordProgression.joinToString(" → "), MaterialTheme.colorScheme.tertiary)
                        }
                    }

                    if (!project.aiInsights.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = project.aiInsights,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. A/B Transport & Instrument Audition Bar
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val playingMidi = isPlaying && playbackSource == PlaybackSource.MIDI
                        Button(
                            onClick = onTogglePlayMidi,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("play_midi_button")
                        ) {
                            Icon(
                                imageVector = if (playingMidi) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = if (playingMidi) "Stop MIDI" else "Play MIDI"
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (playingMidi) "Stop MIDI" else "Play MIDI")
                        }

                        if (loadedClip != null) {
                            val playingOrig = isPlaying && playbackSource == PlaybackSource.ORIGINAL_AUDIO
                            FilledTonalButton(
                                onClick = onTogglePlayOriginal,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("ab_play_original_button")
                            ) {
                                Icon(
                                    imageVector = if (playingOrig) Icons.Rounded.Stop else Icons.Rounded.GraphicEq,
                                    contentDescription = "A/B Play Original Audio"
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (playingOrig) "Stop Audio" else "A/B Audio")
                            }
                        }

                        if (isPlaying) {
                            IconButton(
                                onClick = onStopPlayback,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = "Stop Playback")
                            }
                        }
                    }

                    // Instrument switcher + Zoom controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ExposedDropdownMenuBox(
                            expanded = instrumentMenuExpanded,
                            onExpandedChange = { instrumentMenuExpanded = !instrumentMenuExpanded },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = options.targetInstrument.label,
                                onValueChange = {},
                                readOnly = true,
                                singleLine = true,
                                label = { Text("Synth Voice") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(instrumentMenuExpanded) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = instrumentMenuExpanded,
                                onDismissRequest = { instrumentMenuExpanded = false }
                            ) {
                                GmInstrument.entries.forEach { instr ->
                                    DropdownMenuItem(
                                        text = { Text(instr.label) },
                                        onClick = {
                                            onUpdateOptions { it.copy(targetInstrument = instr) }
                                            instrumentMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        AssistChip(
                            onClick = {
                                zoomScale = when {
                                    zoomScale < 1.1f -> 1.5f
                                    zoomScale < 2.0f -> 2.3f
                                    else -> 0.9f
                                }
                            },
                            label = { Text("${String.format("%.1f", zoomScale)}x") },
                            leadingIcon = { Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom", modifier = Modifier.size(16.dp)) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("piano_roll_zoom_button")
                        )
                    }
                }
            }
        }

        // 3. Interactive Piano Roll Canvas
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("PIANO ROLL EDITOR", style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
                        Text(
                            text = "Tap keys to audition • Tap notes to edit",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    InteractivePianoRoll(
                        notes = project.notes,
                        durationMs = project.durationMs,
                        bpm = project.bpm,
                        playheadMs = if (playbackSource == PlaybackSource.MIDI) playheadMs else 0L,
                        selectedNoteId = selectedNoteId,
                        zoomScale = zoomScale,
                        onSelectNote = onSelectNote,
                        onPreviewKey = onPreviewKey,
                        modifier = Modifier.testTag("piano_roll_canvas")
                    )
                }
            }
        }

        // 4. Selected Note Inspector
        if (selectedNote != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, ElectricCyan)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val label = if (selectedNote.channel == 9) {
                                drumNoteLabel(selectedNote.midiNote)
                            } else {
                                midiNoteToName(selectedNote.midiNote)
                            }
                            Text(
                                text = "Selected: $label (MIDI #${selectedNote.midiNote})",
                                style = MaterialTheme.typography.titleSmall,
                                color = ElectricCyan
                            )
                            Text(
                                text = "Start ${selectedNote.startTimeMs}ms • Dur ${selectedNote.durationMs}ms • Vel ${selectedNote.velocity}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { onTransposeSelectedNote(-1) },
                                modifier = Modifier.size(48.dp).testTag("note_transpose_down")
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = "Transpose Note Down 1 Semitone")
                            }
                            IconButton(
                                onClick = { onTransposeSelectedNote(1) },
                                modifier = Modifier.size(48.dp).testTag("note_transpose_up")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Transpose Note Up 1 Semitone")
                            }
                            IconButton(
                                onClick = onDeleteSelectedNote,
                                modifier = Modifier.size(48.dp).testTag("note_delete_button")
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete Selected Note", tint = CoralAlert)
                            }
                        }
                    }
                }
            }
        }

        // 5. Instant Offline Quantize & Re-Shape Strip
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, tint = WarmAmber, modifier = Modifier.size(18.dp))
                            Text("Quick Offline Quantize & Re-Apply", style = MaterialTheme.typography.titleSmall)
                        }
                        FilledTonalButton(
                            onClick = onReapplyOffline,
                            modifier = Modifier.testTag("reapply_offline_button")
                        ) {
                            Text("Apply")
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        QuantizeGrid.entries.forEach { grid ->
                            FilterChip(
                                selected = options.quantizeGrid == grid,
                                onClick = {
                                    onUpdateOptions { it.copy(quantizeGrid = grid) }
                                    onReapplyOffline()
                                },
                                label = { Text(grid.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }
        }

        // 6. Export & Share MIDI Actions
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val safe = project.title.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "audio2midi" }
                        saveMidiLauncher.launch("$safe.mid")
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("export_midi_button")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save .MID")
                }

                OutlinedButton(
                    onClick = {
                        onShareMidi { chooser ->
                            context.startActivity(chooser)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("share_midi_button")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share .MID")
                }

                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("MIDI Note Sheet", onBuildNoteSheet()))
                        onCopiedNotice("Copied MIDI note sheet to clipboard.")
                    },
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("copy_notes_button")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Note Sheet", modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StatPill(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = accent)
            Text(value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
    }
}
