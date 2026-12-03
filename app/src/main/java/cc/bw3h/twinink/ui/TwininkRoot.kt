package cc.bw3h.twinink.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.bw3h.twinink.session.Dest
import cc.bw3h.twinink.session.SessionViewModel
import cc.bw3h.twinink.ui.canvas.CanvasScreen
import cc.bw3h.twinink.ui.pairing.PairingScreen
import cc.bw3h.twinink.ui.theme.InkNight
import cc.bw3h.twinink.ui.theme.InkVermilion

@Composable
fun TwininkRoot(viewModel: SessionViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    BackHandler(enabled = state.dest == Dest.Canvas) {
        viewModel.requestLeave()
    }

    if (!state.ready) {
        Box(
            modifier
                .fillMaxSize()
                .background(InkNight),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = InkVermilion)
        }
        return
    }

    when (state.dest) {
        Dest.Pairing -> PairingScreen(
            state = state,
            onRelayUrlChange = viewModel::setRelayUrl,
            onJoinCodeChange = viewModel::setJoinCode,
            onRegenerate = viewModel::regenerateCode,
            onHost = viewModel::hostRoom,
            onJoin = viewModel::joinRoom,
            onUseCloudRelay = viewModel::useCloudRelay,
            modifier = modifier,
        )
        Dest.Canvas -> CanvasScreen(
            state = state,
            onBack = viewModel::requestLeave,
            onConfirmLeave = viewModel::confirmLeave,
            onDismissLeave = viewModel::dismissLeave,
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
            onTool = viewModel::updateTool,
            onColor = viewModel::updateColor,
            onWidth = viewModel::updateWidth,
            onTogglePalette = viewModel::togglePalette,
            onRequestClear = viewModel::requestClear,
            onConfirmClear = viewModel::confirmClear,
            onDismissClear = viewModel::dismissClear,
            onStart = viewModel::startStroke,
            onMove = viewModel::appendStroke,
            onEnd = viewModel::endStroke,
            modifier = modifier,
        )
    }
}
