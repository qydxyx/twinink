package cc.bw3h.twinink.ui.pairing

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.bw3h.twinink.session.SessionUiState
import cc.bw3h.twinink.ui.theme.InkMuted
import cc.bw3h.twinink.ui.theme.InkNight
import cc.bw3h.twinink.ui.theme.InkPaper
import cc.bw3h.twinink.ui.theme.InkSuccess
import cc.bw3h.twinink.ui.theme.InkVermilion
import cc.bw3h.twinink.ui.theme.InkVermilionBright
import cc.bw3h.twinink.util.RelayUrls
import cc.bw3h.twinink.wallpaper.WallpaperLauncher
import kotlinx.coroutines.delay

@Composable
fun PairingScreen(
    state: SessionUiState,
    onRelayUrlChange: (String) -> Unit,
    onJoinCodeChange: (String) -> Unit,
    onRegenerate: () -> Unit,
    onHost: () -> Unit,
    onJoin: () -> Unit,
    onUseCloudRelay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    var advanced by remember(state.ready) {
        mutableStateOf(!RelayUrls.isCloudDefault(state.relayUrl))
    }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(InkNight)
            .statusBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            Text(
                text = "双墨",
                style = MaterialTheme.typography.headlineLarge,
                color = InkPaper,
            )
            Text(
                text = "两人一纸，落笔即达。把房间码发给对方即可，不必填写 IP。",
                style = MaterialTheme.typography.bodyLarge,
                color = InkMuted,
                modifier = Modifier.padding(top = 6.dp, bottom = 28.dp),
            )

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("创建房间", style = MaterialTheme.typography.titleLarge, color = InkPaper)
                    Text(
                        text = "把下面的 6 位房间码发给对方",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkMuted,
                        modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                    )
                    Text(
                        text = state.hostedCode.chunked(1).joinToString("  "),
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        fontSize = 28.sp,
                        letterSpacing = 2.sp,
                        color = InkPaper,
                    )
                    if (copied) {
                        Text(
                            text = "房间码已复制",
                            color = InkSuccess,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            textAlign = TextAlign.Center,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onRegenerate) {
                            Text("重新生成", color = InkVermilionBright)
                        }
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(state.hostedCode))
                                copied = true
                            },
                        ) {
                            Text("复制", color = InkVermilionBright)
                        }
                        TextButton(
                            onClick = {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "一起用双墨画画吧，房间码：${state.hostedCode}")
                                }
                                context.startActivity(Intent.createChooser(send, "分享房间码"))
                            },
                        ) {
                            Text("分享", color = InkVermilionBright)
                        }
                    }
                    Button(
                        onClick = onHost,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = InkVermilion,
                            contentColor = InkPaper,
                        ),
                    ) {
                        Text("进入房间")
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("加入房间", style = MaterialTheme.typography.titleLarge, color = InkPaper)
                    OutlinedTextField(
                        value = state.joinCode,
                        onValueChange = onJoinCodeChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        singleLine = true,
                        label = { Text("对方的房间码") },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(onGo = { onJoin() }),
                        colors = fieldColors(),
                    )
                    Button(
                        onClick = onJoin,
                        modifier = Modifier
                            .align(Alignment.End)
                            .padding(top = 12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = InkVermilion,
                            contentColor = InkPaper,
                        ),
                    ) {
                        Text("加入")
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { advanced = !advanced }) {
                Text(
                    text = if (advanced) "收起高级选项" else "高级：自定义中继",
                    color = InkMuted,
                )
            }
            AnimatedVisibility(visible = advanced) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Text("自定义中继", style = MaterialTheme.typography.titleLarge, color = InkPaper)
                        Text(
                            text = "默认走云中继，双方不用填 IP。本地调试时可改为电脑上的中继：模拟器用 ws://10.0.2.2:8787，真机填电脑的局域网地址，并先运行 ./relay/run.sh 或在 cloud-relay 里 wrangler dev。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkMuted,
                            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                        )
                        OutlinedTextField(
                            value = state.relayUrl,
                            onValueChange = onRelayUrlChange,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("中继地址") },
                            colors = fieldColors(),
                        )
                        if (!RelayUrls.isCloudDefault(state.relayUrl)) {
                            OutlinedButton(
                                onClick = onUseCloudRelay,
                                modifier = Modifier.padding(top = 12.dp),
                            ) {
                                Text("恢复云中继")
                            }
                        }
                    }
                }
            }

            if (state.formError != null) {
                Text(
                    text = state.formError,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }

            Spacer(Modifier.height(16.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("主屏与锁屏快照", style = MaterialTheme.typography.titleLarge, color = InkPaper)
                    Text(
                        text = "长按主屏空白处，选「小组件」再选「双墨画布」，即可把画布快照放到主屏。点按组件会打开应用；不能在组件上画。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkMuted,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Text(
                        text = "点下面按钮，把「双墨画布」设为动态壁纸后，多数机型的锁屏也会显示同一张快照。这不是在系统锁屏上实时落笔，系统还可能延迟刷新组件和壁纸。加入房间后会出现「双墨正在同步」通知，用来在后台保持连接；可在通知或应用里结束同步。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkMuted,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    OutlinedButton(
                        onClick = { WallpaperLauncher.openPicker(context) },
                        modifier = Modifier.padding(top = 12.dp),
                    ) {
                        Text("设为锁屏 / 主屏壁纸")
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            Text(
                text = "对画仍在应用内完成。主屏组件和壁纸只展示快照，不会画在系统锁屏上。",
                style = MaterialTheme.typography.bodyMedium,
                color = InkMuted,
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = InkPaper,
    unfocusedTextColor = InkPaper,
    focusedBorderColor = InkVermilion,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedLabelColor = InkMuted,
    unfocusedLabelColor = InkMuted,
    cursorColor = InkVermilionBright,
)
