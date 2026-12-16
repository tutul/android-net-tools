package today.tutul.nettools

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import today.tutul.nettools.net.ssh.TerminalSessions
import today.tutul.nettools.ui.IpScreen
import today.tutul.nettools.ui.IperfScreen
import today.tutul.nettools.ui.PingScreen
import today.tutul.nettools.ui.SshScreen
import today.tutul.nettools.ui.TracerouteScreen
import today.tutul.nettools.ui.theme.NetToolsTheme

class MainActivity : ComponentActivity() {
    /** A tab to switch to, e.g. SSH when the session notification is tapped. */
    private var tabRequest by mutableStateOf<Int?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        tabRequest = requestedTab(intent)
        setContent {
            NetToolsTheme {
                NetToolsApp(tabRequest, onTabRequestHandled = { tabRequest = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        tabRequest = requestedTab(intent)
    }

    private fun requestedTab(intent: Intent?): Int? =
        if (intent?.getBooleanExtra(EXTRA_OPEN_SSH, false) == true) TABS.indexOf("SSH") else null

    companion object {
        const val EXTRA_OPEN_SSH = "today.tutul.nettools.OPEN_SSH"
    }
}

private val TABS = listOf("IP", "Ping", "Traceroute", "iperf3", "SSH")

@Composable
fun NetToolsApp(requestedTab: Int? = null, onTabRequestHandled: () -> Unit = {}) {
    // An open terminal outlives the activity (Android may rebuild the screen while the
    // app is in the background), so come back to it rather than to the first tab.
    var tab by rememberSaveable {
        mutableIntStateOf(if (TerminalSessions.current.value != null) TABS.indexOf("SSH") else 0)
    }
    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            tab = requestedTab
            onTabRequestHandled()
        }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            // Fixed tabs, so none scrolls off a narrow screen; long labels shrink to fit.
            PrimaryTabRow(selectedTabIndex = tab, modifier = Modifier.statusBarsPadding()) {
                TABS.forEachIndexed { i, title ->
                    Tab(
                        selected = tab == i,
                        onClick = { tab = i },
                        text = {
                            Text(
                                title,
                                maxLines = 1,
                                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp),
                            )
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(Modifier.padding(innerPadding).fillMaxSize()) {
            when (tab) {
                0 -> IpScreen()
                1 -> PingScreen()
                2 -> TracerouteScreen()
                3 -> IperfScreen()
                else -> SshScreen()
            }
        }
    }
}
