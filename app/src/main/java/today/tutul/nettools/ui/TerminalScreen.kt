package today.tutul.nettools.ui

import android.content.ClipboardManager
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.connectbot.terminal.ComposeController
import org.connectbot.terminal.ModifierManager
import org.connectbot.terminal.Terminal
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.VTermKey
import today.tutul.nettools.net.ssh.TerminalSession

@Composable
fun TerminalScreen(
    session: TerminalSession,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit,
    onReconnect: () -> Unit,
) {
    val state by session.state.collectAsState()
    val open = state is TerminalSession.State.Open
    val context = LocalContext.current
    val modifiers = remember { ExtraKeyModifiers() }
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    var composeController by remember { mutableStateOf<ComposeController?>(null) }

    fun paste() {
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        if (!text.isNullOrEmpty()) session.emulator.pasteText(text)
    }

    // The Scaffold already pads for the navigation bar; add only the keyboard's extra height.
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                session.server.label,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            when (val s = state) {
                is TerminalSession.State.Closed -> {
                    TextButton(onClick = onDismiss) { Text("Close") }
                    Button(onClick = onReconnect) { Text("Reconnect") }
                }
                else -> {
                    TextButton(onClick = ::paste, enabled = open) { Text("Paste") }
                    OutlinedButton(onClick = onDisconnect) { Text("Disconnect") }
                }
            }
        }
        when (val s = state) {
            is TerminalSession.State.Connecting -> Status("Opening shell…")
            is TerminalSession.State.Closed -> Status(s.reason, error = true)
            else -> {}
        }
        Terminal(
            terminalEmulator = session.emulator,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            initialFontSize = 12.sp,
            keyboardEnabled = open,
            modifierManager = modifiers,
            onPasteRequest = ::paste,
            onComposeControllerAvailable = { composeController = it },
            // The terminal would otherwise swallow Back (including the back gesture,
            // which arrives as a Back key), trapping you on this screen. Hand it to the
            // activity: the app goes to the background and the session stays open.
            onInterceptKey = { event ->
                if (event.key == Key.Back) {
                    if (event.type == KeyEventType.KeyUp) backDispatcher?.onBackPressed()
                    true
                } else {
                    false
                }
            },
        )
        if (open) ExtraKeys(session.emulator, modifiers, composeController)
    }
}

@Composable
private fun Status(text: String, error: Boolean = false) {
    Text(
        text,
        color = if (error) MaterialTheme.colorScheme.error else Color.LightGray,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/**
 * The on-screen Ctrl key. It's one-shot: it applies to the next key, from this row
 * or the soft keyboard, then releases (termlib calls [clearTransients]).
 */
private class ExtraKeyModifiers : ModifierManager {
    var ctrl by mutableStateOf(false)

    override fun isCtrlActive() = ctrl
    override fun isAltActive() = false
    override fun isShiftActive() = false
    override fun clearTransients() {
        ctrl = false
    }

    // termlib's modifier bits (KeyboardHandler.MODIFIER_CTRL).
    fun mask() = if (ctrl) MODIFIER_CTRL else 0

    private companion object {
        const val MODIFIER_CTRL = 4
    }
}

/**
 * Keys a phone keyboard lacks: Esc, Tab, Ctrl, arrows (↑ recalls shell history) and
 * common symbols, plus 中, which switches the keyboard to full text input for Chinese.
 */
@Composable
private fun ExtraKeys(emulator: TerminalEmulator, modifiers: ExtraKeyModifiers, compose: ComposeController?) {
    // The terminal normally takes raw keys, so Gboard offers only Latin layouts. Compose
    // mode lets the keyboard compose text (Zhuyin, pinyin…) that Enter then sends.
    var composing by remember { mutableStateOf(false) }
    fun key(code: Int) {
        emulator.dispatchKey(modifiers.mask(), code)
        modifiers.clearTransients()
    }

    fun char(c: Char) {
        emulator.dispatchCharacter(modifiers.mask(), c.code)
        modifiers.clearTransients()
    }

    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (compose != null) {
            ExtraKey("中", active = composing) {
                compose.toggleComposeMode()
                composing = compose.isComposeModeActive
            }
        }
        ExtraKey("Esc") { key(VTermKey.ESCAPE) }
        ExtraKey("Tab") { key(VTermKey.TAB) }
        ExtraKey("Ctrl", active = modifiers.ctrl) { modifiers.ctrl = !modifiers.ctrl }
        ExtraKey("↑") { key(VTermKey.UP) }
        ExtraKey("↓") { key(VTermKey.DOWN) }
        ExtraKey("←") { key(VTermKey.LEFT) }
        ExtraKey("→") { key(VTermKey.RIGHT) }
        ExtraKey("Home") { key(VTermKey.HOME) }
        ExtraKey("End") { key(VTermKey.END) }
        for (c in "|~/-") ExtraKey(c.toString()) { char(c) }
    }
}

@Composable
private fun ExtraKey(label: String, active: Boolean = false, onClick: () -> Unit) {
    val padding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
    if (active) {
        Button(onClick = onClick, contentPadding = padding) { Text(label) }
    } else {
        FilledTonalButton(onClick = onClick, contentPadding = padding) { Text(label) }
    }
}
