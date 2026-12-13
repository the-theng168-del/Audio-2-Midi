package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.MidiNoteEvent
import com.example.model.drumNoteLabel
import com.example.model.isBlackKey
import com.example.model.midiNoteToName
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MintSignal
import com.example.ui.theme.NeonViolet
import com.example.ui.theme.WarmAmber
import kotlin.math.max
import kotlin.math.min

@Composable
fun WaveformPreviewStrip(
    peaks: List<Float>,
    playheadFraction: Float = 0f,
    accentColor: Color = ElectricCyan,
    modifier: Modifier = Modifier
) {
    val barBg = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier = modifier) {
        val count = peaks.size.coerceAtLeast(1)
        val barWidth = size.width / count.toFloat()
        val gap = (barWidth * 0.25f).coerceAtLeast(1f)
        val drawW = (barWidth - gap).coerceAtLeast(1.5f)
        val midY = size.height / 2f

        for (i in 0 until count) {
            val amp = peaks[i].coerceIn(0.05f, 1f)
            val barH = amp * (size.height * 0.88f)
            val x = i * barWidth
            val isPlayed = (i.toFloat() / count) <= playheadFraction && playheadFraction > 0f
            val color = if (isPlayed) WarmAmber else accentColor.copy(alpha = 0.78f)
            drawRoundRect(
                color = color,
                topLeft = Offset(x, midY - barH / 2f),
                size = Size(drawW, barH),
                cornerRadius = CornerRadius(drawW / 2f, drawW / 2f)
            )
        }
        if (playheadFraction > 0f) {
            val px = (playheadFraction.coerceIn(0f, 1f)) * size.width
            drawLine(
                color = WarmAmber,
                start = Offset(px, 0f),
                end = Offset(px, size.height),
                strokeWidth = 2.dp.toPx()
            )
        }
        // Subtle baseline
        drawLine(
            color = barBg.copy(alpha = 0.5f),
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = 1f
        )
    }
}

@Composable
fun InteractivePianoRoll(
    notes: List<MidiNoteEvent>,
    durationMs: Long,
    bpm: Int,
    playheadMs: Long,
    selectedNoteId: String?,
    zoomScale: Float,
    onSelectNote: (String?) -> Unit,
    onPreviewKey: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDrumTrack = remember(notes) { notes.isNotEmpty() && notes.all { it.channel == 9 } }
    val pitchRange = remember(notes, isDrumTrack) {
        if (isDrumTrack) {
            34..54
        } else if (notes.isEmpty()) {
            48..84
        } else {
            val minN = (notes.minOf { it.midiNote } - 4).coerceAtLeast(24)
            val maxN = (notes.maxOf { it.midiNote } + 4).coerceAtMost(108)
            val ensuredMax = max(maxN, minN + 18)
            minN..ensuredMax
        }
    }

    val numRows = (pitchRange.last - pitchRange.first + 1).coerceAtLeast(16)
    val rowHeightDp = 22.dp
    val totalHeightDp = rowHeightDp * numRows

    val totalDurationMs = max(
        durationMs,
        (notes.maxOfOrNull { it.startTimeMs + it.durationMs } ?: 4000L) + 500L
    )
    val pxPerSecDp = 110f * zoomScale
    val gridWidthDp = ((totalDurationMs / 1000f) * pxPerSecDp).coerceAtLeast(360f).dp

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val scrollState = rememberScrollState()

    val surfaceBg = MaterialTheme.colorScheme.surfaceContainerLowest
    val rowLight = MaterialTheme.colorScheme.surface
    val rowDark = MaterialTheme.colorScheme.surfaceContainerLow
    val gridLineColor = MaterialTheme.colorScheme.outlineVariant
    val beatLineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val labelTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(totalHeightDp.coerceIn(280.dp, 420.dp))
            .background(surfaceBg)
    ) {
        // Left Piano Keyboard Gutter
        Canvas(
            modifier = Modifier
                .width(56.dp)
                .fillMaxHeight()
                .pointerInput(pitchRange) {
                    detectTapGestures { offset ->
                        val rowH = size.height.toFloat() / numRows.toFloat()
                        val rowFromTop = (offset.y / rowH).toInt().coerceIn(0, numRows - 1)
                        val midi = pitchRange.last - rowFromTop
                        onPreviewKey(midi)
                    }
                }
        ) {
            val rowH = size.height / numRows.toFloat()
            for (r in 0 until numRows) {
                val midi = pitchRange.last - r
                val y = r * rowH
                val black = !isDrumTrack && isBlackKey(midi)
                drawRect(
                    color = if (black) Color(0xFF151924) else Color(0xFF283145),
                    topLeft = Offset(0f, y),
                    size = Size(size.width, rowH - 1f)
                )
                val showLabel = isDrumTrack && midi in listOf(36, 38, 42, 45, 46, 49) ||
                    (!isDrumTrack && (midi % 12 == 0 || midi == pitchRange.last))
                if (showLabel) {
                    val label = if (isDrumTrack) drumNoteLabel(midi) else midiNoteToName(midi)
                    val measured = textMeasurer.measure(
                        text = label,
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (midi % 12 == 0) ElectricCyan else Color(0xFFD6E0F5)
                        )
                    )
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(6f, y + (rowH - measured.size.height) / 2f)
                    )
                }
            }
        }

        // Scrollable Piano Roll Note Grid
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(scrollState)
        ) {
            Canvas(
                modifier = Modifier
                    .width(gridWidthDp)
                    .fillMaxHeight()
                    .pointerInput(notes, totalDurationMs, pitchRange) {
                        detectTapGestures { tap ->
                            val rowH = size.height.toFloat() / numRows.toFloat()
                            val tappedNote = notes.lastOrNull { n ->
                                val x1 = (n.startTimeMs.toFloat() / totalDurationMs) * size.width
                                val x2 = ((n.startTimeMs + n.durationMs).toFloat() / totalDurationMs) * size.width
                                val rowIdx = pitchRange.last - n.midiNote
                                val y1 = rowIdx * rowH
                                val y2 = y1 + rowH
                                tap.x in (x1 - 8f)..(x2 + 8f) && tap.y in (y1 - 4f)..(y2 + 4f)
                            }
                            onSelectNote(tappedNote?.id)
                        }
                    }
            ) {
                val rowH = size.height / numRows.toFloat()

                // Pitch rows
                for (r in 0 until numRows) {
                    val midi = pitchRange.last - r
                    val y = r * rowH
                    val black = !isDrumTrack && isBlackKey(midi)
                    drawRect(
                        color = if (black) rowDark else rowLight,
                        topLeft = Offset(0f, y),
                        size = Size(size.width, rowH)
                    )
                    drawLine(
                        color = if (midi % 12 == 0) beatLineColor else gridLineColor.copy(alpha = 0.45f),
                        start = Offset(0f, y + rowH),
                        end = Offset(size.width, y + rowH),
                        strokeWidth = if (midi % 12 == 0) 1.5f else 1f
                    )
                }

                // Vertical Beat Gridlines
                val beatMs = (60_000.0 / bpm.coerceIn(40, 240))
                var beatNum = 0
                var tMs = 0.0
                while (tMs <= totalDurationMs) {
                    val x = ((tMs / totalDurationMs) * size.width).toFloat()
                    val isBar = beatNum % 4 == 0
                    drawLine(
                        color = if (isBar) beatLineColor else gridLineColor.copy(alpha = 0.5f),
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = if (isBar) 1.8f else 1f
                    )
                    if (isBar) {
                        val barLabel = textMeasurer.measure(
                            text = "${(beatNum / 4) + 1}",
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.sp,
                                color = labelTextColor
                            )
                        )
                        drawText(barLabel, topLeft = Offset(x + 4f, 3f))
                    }
                    tMs += beatMs
                    beatNum++
                }

                // Note Blocks
                val padY = max(1.5f, rowH * 0.12f)
                val noteH = max(4f, rowH - padY * 2f)
                for (note in notes) {
                    if (note.midiNote !in pitchRange) continue
                    val rowIdx = pitchRange.last - note.midiNote
                    val x = (note.startTimeMs.toFloat() / totalDurationMs) * size.width
                    val w = ((note.durationMs.toFloat() / totalDurationMs) * size.width).coerceAtLeast(10f)
                    val y = rowIdx * rowH + padY

                    val isSelected = note.id == selectedNoteId
                    val baseColor = when {
                        note.channel == 9 -> WarmAmber
                        note.velocity >= 100 -> ElectricCyan
                        note.velocity >= 65 -> MintSignal
                        else -> NeonViolet
                    }

                    drawRoundRect(
                        color = baseColor.copy(alpha = if (isSelected) 1f else 0.85f),
                        topLeft = Offset(x, y),
                        size = Size(w, noteH),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                    if (isSelected) {
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(x - 1f, y - 1f),
                            size = Size(w + 2f, noteH + 2f),
                            cornerRadius = CornerRadius(5f, 5f),
                            style = Stroke(width = with(density) { 2.dp.toPx() })
                        )
                    }

                    if (w > 34f && rowH >= 15f) {
                        val name = if (note.channel == 9) drumNoteLabel(note.midiNote) else midiNoteToName(note.midiNote)
                        val measured = textMeasurer.measure(
                            text = name,
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF061018)
                            )
                        )
                        if (measured.size.width + 6 < w) {
                            drawText(
                                textLayoutResult = measured,
                                topLeft = Offset(x + 4f, y + (noteH - measured.size.height) / 2f)
                            )
                        }
                    }
                }

                // Playhead Cursor
                if (playheadMs > 0L) {
                    val px = ((playheadMs.toFloat() / totalDurationMs) * size.width).coerceIn(0f, size.width)
                    drawLine(
                        color = WarmAmber,
                        start = Offset(px, 0f),
                        end = Offset(px, size.height),
                        strokeWidth = with(density) { 2.dp.toPx() }
                    )
                }
            }
        }
    }
}
