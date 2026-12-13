package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Piano
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.ConversionOptions
import com.example.model.GmInstrument
import com.example.model.MusicalScale
import com.example.model.ProcessingEngine
import com.example.model.QuantizeGrid
import com.example.model.TranscriptionMode
import com.example.model.VelocityCurve
import com.example.model.midiNoteToName
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ConversionOptionsPanel(
    options: ConversionOptions,
    offlineModeEnabled: Boolean,
    onUpdateOptions: ((ConversionOptions) -> ConversionOptions) -> Unit,
    onApplyPreset: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAdvanced by remember { mutableStateOf(true) }
    var instrumentExpanded by remember { mutableStateOf(false) }
    var scaleExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Quick Studio Presets
        Text(
            text = "QUICK STUDIO PRESETS",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("Piano & Chords", "Vocal / Lead", "Bassline", "Drum Beat", "Raw Human").forEach { preset ->
                SuggestionChip(
                    onClick = { onApplyPreset(preset) },
                    label = { Text(preset, style = MaterialTheme.typography.labelLarge) },
                    modifier = Modifier.testTag("preset_${preset.lowercase().replace(" ", "_")}")
                )
            }
        }

        // Processing Engine Selector
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text("Conversion Engine", style = MaterialTheme.typography.titleMedium)
                }

                ProcessingEngine.entries.forEach { engine ->
                    val selected = options.engine == engine
                    val icon = when (engine) {
                        ProcessingEngine.HYBRID_AI -> Icons.Rounded.AutoAwesome
                        ProcessingEngine.AI_CLOUD -> Icons.Rounded.Bolt
                        ProcessingEngine.OFFLINE_DSP -> Icons.Rounded.WifiOff
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onUpdateOptions { it.copy(engine = engine) } }
                            .testTag("engine_${engine.name.lowercase()}"),
                        colors = CardDefaults.cardColors(
                            containerColor = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            }
                        ),
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = engine.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (engine == ProcessingEngine.OFFLINE_DSP && offlineModeEnabled) {
                                        "${engine.subtitle} (Active)"
                                    } else engine.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Transcription Mode & Target Instrument
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(8.dp))
                    Text("Transcription Mode & Instrument", style = MaterialTheme.typography.titleMedium)
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TranscriptionMode.entries.forEach { mode ->
                        val isSelected = options.transcriptionMode == mode
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                onUpdateOptions {
                                    val instr = if (mode == TranscriptionMode.PERCUSSION) {
                                        GmInstrument.DRUM_KIT
                                    } else if (it.targetInstrument == GmInstrument.DRUM_KIT) {
                                        GmInstrument.ACOUSTIC_GRAND_PIANO
                                    } else it.targetInstrument
                                    it.copy(transcriptionMode = mode, targetInstrument = instr)
                                }
                            },
                            label = { Text(mode.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.secondary
                            ),
                            modifier = Modifier.testTag("mode_${mode.name.lowercase()}")
                        )
                    }
                }

                Text(
                    text = options.transcriptionMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Target GM Instrument Dropdown
                ExposedDropdownMenuBox(
                    expanded = instrumentExpanded,
                    onExpandedChange = { instrumentExpanded = !instrumentExpanded }
                ) {
                    OutlinedTextField(
                        value = "${options.targetInstrument.label} (GM #${options.targetInstrument.program})",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Target MIDI Instrument") },
                        leadingIcon = { Icon(Icons.Rounded.Piano, contentDescription = null) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = instrumentExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                            .testTag("instrument_dropdown")
                    )
                    ExposedDropdownMenu(
                        expanded = instrumentExpanded,
                        onDismissRequest = { instrumentExpanded = false }
                    ) {
                        GmInstrument.entries.forEach { instr ->
                            DropdownMenuItem(
                                text = { Text("${instr.label} (GM #${instr.program})") },
                                onClick = {
                                    onUpdateOptions { it.copy(targetInstrument = instr) }
                                    instrumentExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        }

        // Rhythm, Quantize, Key & Pitch Parameters
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAdvanced = !showAdvanced }
                        .testTag("toggle_advanced_options"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(Modifier.width(8.dp))
                        Text("Timing, Pitch & Cleanup Options", style = MaterialTheme.typography.titleMedium)
                    }
                    Icon(
                        imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (showAdvanced) "Collapse options" else "Expand options"
                    )
                }

                AnimatedVisibility(visible = showAdvanced) {
                    Column(
                        modifier = Modifier.padding(top = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Quantize Grid
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Quantize Grid", style = MaterialTheme.typography.titleSmall)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                QuantizeGrid.entries.forEach { grid ->
                                    FilterChip(
                                        selected = options.quantizeGrid == grid,
                                        onClick = { onUpdateOptions { it.copy(quantizeGrid = grid) } },
                                        label = { Text(grid.label, style = MaterialTheme.typography.labelMedium) },
                                        modifier = Modifier.testTag("quantize_${grid.name.lowercase()}")
                                    )
                                }
                            }
                        }

                        // Scale Snap Dropdown
                        ExposedDropdownMenuBox(
                            expanded = scaleExpanded,
                            onExpandedChange = { scaleExpanded = !scaleExpanded }
                        ) {
                            OutlinedTextField(
                                value = options.scaleSnap.label,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Key / Scale Snap") },
                                leadingIcon = { Icon(Icons.Rounded.MusicNote, contentDescription = null) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = scaleExpanded) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                                    .testTag("scale_dropdown")
                            )
                            ExposedDropdownMenu(
                                expanded = scaleExpanded,
                                onDismissRequest = { scaleExpanded = false }
                            ) {
                                MusicalScale.entries.forEach { scale ->
                                    DropdownMenuItem(
                                        text = { Text(scale.label) },
                                        onClick = {
                                            onUpdateOptions { it.copy(scaleSnap = scale) }
                                            scaleExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        // Auto BPM + Time Signature
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Auto-Detect Tempo (BPM)", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (options.autoDetectBpm) "Calculated from audio onsets" else "Locked to ${options.manualBpm} BPM",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = options.autoDetectBpm,
                                onCheckedChange = { auto -> onUpdateOptions { it.copy(autoDetectBpm = auto) } },
                                modifier = Modifier.testTag("auto_bpm_switch")
                            )
                        }

                        if (!options.autoDetectBpm) {
                            Column {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Manual Tempo", style = MaterialTheme.typography.bodyMedium)
                                    Text("${options.manualBpm} BPM", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                                Slider(
                                    value = options.manualBpm.toFloat(),
                                    onValueChange = { v -> onUpdateOptions { it.copy(manualBpm = v.roundToInt()) } },
                                    valueRange = 40f..240f
                                )
                            }
                        }

                        // Time Signature Chips
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Time Signature", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(4 to 4, 3 to 4, 6 to 8, 2 to 4).forEach { (num, den) ->
                                    val sel = options.timeSignatureNumerator == num && options.timeSignatureDenominator == den
                                    FilterChip(
                                        selected = sel,
                                        onClick = {
                                            onUpdateOptions {
                                                it.copy(timeSignatureNumerator = num, timeSignatureDenominator = den)
                                            }
                                        },
                                        label = { Text("$num/$den", style = MaterialTheme.typography.labelMedium) }
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        // Note Sensitivity Slider
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Detection Sensitivity", style = MaterialTheme.typography.titleSmall)
                                Text("${(options.sensitivity * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            Slider(
                                value = options.sensitivity,
                                onValueChange = { v -> onUpdateOptions { it.copy(sensitivity = v) } },
                                valueRange = 0.15f..0.95f,
                                colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary)
                            )
                        }

                        // Min Note Duration Slider
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Min Note Duration", style = MaterialTheme.typography.titleSmall)
                                Text("${options.minNoteDurationMs} ms", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            Slider(
                                value = options.minNoteDurationMs.toFloat(),
                                onValueChange = { v -> onUpdateOptions { it.copy(minNoteDurationMs = (v / 10f).roundToInt() * 10) } },
                                valueRange = 30f..250f
                            )
                        }

                        // Pitch Range Filter Slider
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Pitch Range Filter", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${midiNoteToName(options.minMidiNote)} – ${midiNoteToName(options.maxMidiNote)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            RangeSlider(
                                value = options.minMidiNote.toFloat()..options.maxMidiNote.toFloat(),
                                onValueChange = { range ->
                                    val minN = range.start.roundToInt().coerceIn(24, 84)
                                    val maxN = range.endInclusive.roundToInt().coerceIn(minN + 12, 108)
                                    onUpdateOptions { it.copy(minMidiNote = minN, maxMidiNote = maxN) }
                                },
                                valueRange = 24f..108f
                            )
                        }

                        // Transpose Semitones Slider
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Transpose", style = MaterialTheme.typography.titleSmall)
                                val sign = if (options.transposeSemitones > 0) "+" else ""
                                Text(
                                    "$sign${options.transposeSemitones} st",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            Slider(
                                value = options.transposeSemitones.toFloat(),
                                onValueChange = { v -> onUpdateOptions { it.copy(transposeSemitones = v.roundToInt()) } },
                                valueRange = -12f..12f,
                                steps = 23
                            )
                        }

                        // Velocity Curve
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Velocity Curve", style = MaterialTheme.typography.titleSmall)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VelocityCurve.entries.forEach { curve ->
                                    FilterChip(
                                        selected = options.velocityCurve == curve,
                                        onClick = { onUpdateOptions { it.copy(velocityCurve = curve) } },
                                        label = { Text(curve.label, style = MaterialTheme.typography.labelMedium) }
                                    )
                                }
                            }
                        }

                        // Toggles: Pitch Bend, Remove Ghost Notes, Merge Repeated
                        ToggleOptionRow(
                            title = "Extract Pitch Bend / Vibrato",
                            subtitle = "Preserves microtonal bends in monophonic mode",
                            checked = options.extractPitchBend,
                            onCheckedChange = { c -> onUpdateOptions { it.copy(extractPitchBend = c) } }
                        )
                        ToggleOptionRow(
                            title = "Filter Harmonic Ghost Notes",
                            subtitle = "Suppresses quiet overtones & transient clicks",
                            checked = options.removeGhostNotes,
                            onCheckedChange = { c -> onUpdateOptions { it.copy(removeGhostNotes = c) } }
                        )
                        ToggleOptionRow(
                            title = "Merge Repeated Adjacent Notes",
                            subtitle = "Smooths legato notes across brief gaps",
                            checked = options.mergeRepeatedNotes,
                            onCheckedChange = { c -> onUpdateOptions { it.copy(mergeRepeatedNotes = c) } }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleOptionRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
