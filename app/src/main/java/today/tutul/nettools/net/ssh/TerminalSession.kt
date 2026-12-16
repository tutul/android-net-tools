package today.tutul.nettools.net.ssh

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory

/**
 * One live terminal: an SSH shell wired to a termlib emulator. It belongs to no
 * screen, so it survives the activity going away; SshSessionService keeps the
 * process alive meanwhile.
 */
class TerminalSession(
    val server: SshServer,
    private val connection: SshConnection,
) {
    sealed interface State {
        data object Connecting : State
        data object Open : State
        data class Closed(val reason: String) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Keystrokes arrive on the UI or native thread; the network write happens on IO.
    private val toServer = Channel<ByteArray>(Channel.UNLIMITED)
    @Volatile private var shell: SshShell? = null

    private val _state = MutableStateFlow<State>(State.Connecting)
    val state: StateFlow<State> = _state

    val emulator: TerminalEmulator = TerminalEmulatorFactory.create(
        onKeyboardInput = { toServer.trySend(it) },
        onResize = { size ->
            shell?.let { sh -> scope.launch { runCatching { sh.resize(size.columns, size.rows) } } }
        },
        // OSC 52: a server never gets to write to the phone's clipboard.
        onClipboardCopy = null,
    )

    fun start() {
        scope.launch {
            try {
                val size = emulator.dimensions
                val sh = connection.openShell(size.columns, size.rows)
                shell = sh
                // The screen may have resized while the shell was opening, when there was
                // no shell to tell; catch the server up.
                val now = emulator.dimensions
                if (now.columns != size.columns || now.rows != size.rows) sh.resize(now.columns, now.rows)
                _state.value = State.Open
                launch {
                    for (bytes in toServer) sh.write(bytes)
                }
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = sh.fromServer.read(buffer)
                    if (n < 0) break
                    emulator.writeInput(buffer, 0, n)
                }
                close("Session ended")
            } catch (e: Exception) {
                close(e.message ?: "Connection lost")
            }
        }
    }

    @Synchronized
    fun close(reason: String = "Disconnected") {
        if (_state.value is State.Closed) return
        _state.value = State.Closed(reason)
        toServer.close()
        runCatching { shell?.close() }
        runCatching { connection.close() }
        scope.cancel()
    }

    /** Frees the emulator once no screen shows it any more. Call after [close]. */
    fun dispose() {
        close()
        emulator.close()
    }
}

/** The one terminal session the app keeps open at a time, shared by the UI and the service. */
object TerminalSessions {
    val current = MutableStateFlow<TerminalSession?>(null)
}
