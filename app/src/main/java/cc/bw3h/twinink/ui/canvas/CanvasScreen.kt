package cc.bw3h.twinink.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.EditOff
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import cc.bw3h.twinink.data.protocol.Tool
import cc.bw3h.twinink.session.ConnStatus
import cc.bw3h.twinink.session.InkPalette
import cc.bw3h.twinink.session.SessionUiState
import cc.bw3h.twinink.ui.theme.InkBar
import cc.bw3h.twinink.ui.theme.InkBurgundy
import cc.bw3h.twinink.ui.theme.InkDanger
import cc.bw3h.twinink.ui.theme.InkMuted
import cc.bw3h.twinink.ui.theme.InkNavy
import cc.bw3h.twinink.ui.theme.InkNight
import cc.bw3h.twinink.ui.theme.InkPaper
import cc.bw3h.twinink.ui.theme.InkSuccess
import cc.bw3h.twinink.ui.theme.InkVermilionBright
import cc.bw3h.twinink.ui.theme.InkWarn
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun CanvasScreen(
    state: SessionUiState,
    onBack: () -> Unit,
    onConfirmLeave: () -> Unit,
    onDismissLeave: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onTool: (Tool) -> Unit,
    onColor: (String) -> Unit,
    onWidth: (Float) -> Unit,
    onTogglePalette: () -> Unit,
    onRequestClear: () -> Unit,
    onConfirmClear: () -> Unit,
    onDismissClear: () -> Unit,
    onStart: (Float, Float, Float?, Long) -> Unit,
    onMove: (Float, Float, Float?, Long) -> Unit,
    onEnd: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            val delayMs = 1000L - (System.currentTimeMillis() % 1000L)
            delay(delayMs.coerceIn(20L, 1000L))
        }
    }

    Box(modifier.fillMaxSize().background(InkNight)) {
        if (state.showDiptych) {
            Row(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(
                            Brush.verticalGradient(
                                listOf(InkNavy, Color(0xFF0C1018), InkNight),
                            ),
                        ),
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(
                            Brush.verticalGradient(
                                listOf(InkBurgundy, Color(0xFF140C10), InkNight),
                            ),
                        ),
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 56.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = now.format(TIME_FMT),
                color = InkPaper,
                fontSize = 82.sp,
                fontWeight = FontWeight.ExtraLight,
                letterSpacing = (-2).sp,
                lineHeight = 86.sp,
            )
            Text(
                text = now.format(DATE_FMT),
                color = InkPaper.copy(alpha = 0.82f),
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(12.dp))
            StatusChip(state)
        }

        DrawingSurface(
            strokes = state.strokes,
            onStart = onStart,
            onMove = onMove,
            onEnd = onEnd,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1f),
        )

        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(8.dp)
                .zIndex(2f),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "离开房间",
                tint = InkPaper,
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .zIndex(2f)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedVisibility(visible = state.paletteOpen) {
                PaletteBar(
                    selectedColor = state.colorHex,
                    selectedWidth = state.width,
                    onColor = onColor,
                    onWidth = onWidth,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            Toolbar(
                state = state,
                onUndo = onUndo,
                onRedo = onRedo,
                onTool = onTool,
                onTogglePalette = onTogglePalette,
                onRequestClear = onRequestClear,
            )
        }
    }

    if (state.confirmClear) {
        AlertDialog(
            onDismissRequest = onDismissClear,
            title = { Text("清空画布？") },
            text = { Text("双方的笔迹都会被清除，而且无法撤销。") },
            confirmButton = {
                TextButton(onClick = onConfirmClear) { Text("清空", color = InkDanger) }
            },
            dismissButton = {
                TextButton(onClick = onDismissClear) { Text("取消") }
            },
        )
    }
    if (state.confirmLeave) {
        AlertDialog(
            onDismissRequest = onDismissLeave,
            title = { Text("离开房间？") },
            text = { Text("离开后将断开同步。画布仍保留在中继内存里，同一房间码可以再加入。") },
            confirmButton = {
                TextButton(onClick = onConfirmLeave) { Text("离开") }
            },
            dismissButton = {
                TextButton(onClick = onDismissLeave) { Text("继续画") }
            },
        )
    }
}

@Composable
private fun StatusChip(state: SessionUiState) {
    val (label, color) = when (state.status) {
        ConnStatus.Paired -> "已连接 · 双人" to InkSuccess
        ConnStatus.Alone -> "房间中只有你 · ${state.roomCode}" to InkWarn
        ConnStatus.Connecting -> (state.statusDetail ?: "正在连接中继…") to InkMuted
        ConnStatus.Reconnecting -> (state.statusDetail ?: "无法连接到中继，正在重试…") to InkWarn
        ConnStatus.Error -> (state.statusDetail ?: "连接出错") to InkDanger
        ConnStatus.Disconnected -> "已断开" to InkDanger
    }
    Text(
        text = label,
        color = color,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.35f))
            .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
private fun Toolbar(
    state: SessionUiState,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onTool: (Tool) -> Unit,
    onTogglePalette: () -> Unit,
    onRequestClear: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(28.dp))
            .background(InkBar)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolIcon("撤销", Icons.Filled.Undo, enabled = state.canUndo, selected = false, onClick = onUndo)
        ToolIcon("重做", Icons.Filled.Redo, enabled = state.canRedo, selected = false, onClick = onRedo)
        ToolIcon("画笔", Icons.Filled.Brush, enabled = true, selected = state.tool == Tool.Pen) {
            onTool(Tool.Pen)
        }
        ToolIcon("橡皮", Icons.Filled.EditOff, enabled = true, selected = state.tool == Tool.Eraser) {
            onTool(Tool.Eraser)
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .clickable(onClick = onTogglePalette),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(state.colorHex.toComposeColor())
                    .border(1.5.dp, InkPaper.copy(alpha = 0.7f), CircleShape),
            )
        }
        ToolIcon("清空", Icons.Filled.Clear, enabled = state.strokes.isNotEmpty(), selected = false) {
            onRequestClear()
        }
    }
}

@Composable
private fun ToolIcon(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tint = when {
        !enabled -> InkMuted.copy(alpha = 0.35f)
        selected -> InkVermilionBright
        else -> InkPaper
    }
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp)) {
        Icon(imageVector = icon, contentDescription = label, tint = tint)
    }
}

@Composable
private fun PaletteBar(
    selectedColor: String,
    selectedWidth: Float,
    onColor: (String) -> Unit,
    onWidth: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(InkBar)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InkPalette.colors.forEach { swatch ->
                val selected = swatch.hex.equals(selectedColor, ignoreCase = true)
                Box(
                    Modifier
                        .size(if (selected) 28.dp else 24.dp)
                        .clip(CircleShape)
                        .background(swatch.hex.toComposeColor())
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) InkPaper else InkPaper.copy(alpha = 0.35f),
                            shape = CircleShape,
                        )
                        .clickable { onColor(swatch.hex) },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InkPalette.widths.forEach { width ->
                val selected = width == selectedWidth
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { onWidth(width) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(28.dp)
                            .height((width * 800f).dp.coerceIn(2.dp, 16.dp))
                            .clip(CircleShape)
                            .background(InkPaper),
                    )
                }
            }
        }
    }
}

private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val DATE_FMT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.SIMPLIFIED_CHINESE)
