package app.x3pro.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.x3pro.R
import app.x3pro.connection.CarLink
import app.x3pro.connection.ConnectionPhase
import app.x3pro.connection.ConnectionSnapshot
import app.x3pro.connection.ConnectionStateHolder
import app.x3pro.connection.WirelessPhase
import app.x3pro.ui.theme.Accent
import app.x3pro.ui.theme.Caution
import app.x3pro.ui.theme.Danger
import app.x3pro.ui.theme.OnAccent
import app.x3pro.ui.theme.OutlineSubtle
import app.x3pro.ui.theme.Positive
import app.x3pro.ui.theme.SurfaceCard
import app.x3pro.ui.theme.SurfaceCardHi
import app.x3pro.ui.theme.TextHi
import app.x3pro.ui.theme.TextLo

/** Live [ConnectionSnapshot] bridged from the plain observable holder into Compose state. */
@Composable
fun connectionSnapshot(): State<ConnectionSnapshot> {
    val state = remember { mutableStateOf(ConnectionStateHolder.snapshot) }
    DisposableEffect(Unit) {
        val l: (ConnectionSnapshot) -> Unit = { state.value = it }
        ConnectionStateHolder.addListener(l)
        state.value = ConnectionStateHolder.snapshot
        onDispose { ConnectionStateHolder.removeListener(l) }
    }
    return state
}

data class HomeActions(
    val onConnectWireless: () -> Unit,
    val onSettings: () -> Unit,
)

@Composable
fun HomeScreen(actions: HomeActions) {
    val snapshot by connectionSnapshot()
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { inner ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(inner)) {
            // The status hero fills most of the first screen so it is the first thing seen;
            // the tool buttons sit below it (and peek in, so it's obvious there's more).
            val heroHeight = maxHeight * 0.78f
            // Scale the circle to the screen so it fits on small / zoomed-in displays.
            val circle = minOf(200.dp, maxWidth * 0.52f, maxHeight * 0.27f)
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
            ) {
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(IconCar, null, tint = TextHi, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.size(10.dp))
                    Text("X3Pro", style = MaterialTheme.typography.headlineMedium)
                }
                Text(
                    stringResource(R.string.ui_home_tagline),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextLo,
                    modifier = Modifier.padding(top = 2.dp, start = 2.dp),
                )

                Box(
                    Modifier.fillMaxWidth().heightIn(min = heroHeight - 80.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    StatusHero(snapshot, circle, actions.onConnectWireless)
                }

                SectionLabel(stringResource(R.string.ui_home_section_tools))
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                ) {
                    // Everything else (head unit server, setup, diagnostics, updates) lives in Settings.
                    ToolRow(IconSettings, stringResource(R.string.ui_home_tool_settings), actions.onSettings)
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

private data class StatusUi(val title: String, val subtitle: String, val color: Color, val icon: ImageVector, val busy: Boolean)

/** Big centred status circle + text, with the Wi-Fi alternative underneath. */
@Composable
private fun StatusHero(s: ConnectionSnapshot, circle: Dp, onConnectWireless: () -> Unit) {
    val ui = statusUi(s)
    val context = LocalContext.current
    // Hidden unlock for Settings > Advanced: 30 quick taps on the status, like
    // Android's developer options. Deliberately no ripple/feedback per tap.
    val taps = remember { intArrayOf(0) }
    val lastTap = remember { longArrayOf(0L) }
    val noRipple = remember { MutableInteractionSource() }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Column(
        Modifier.fillMaxWidth().clickable(interactionSource = noRipple, indication = null) {
            val now = android.os.SystemClock.elapsedRealtime()
            taps[0] = if (now - lastTap[0] > TAP_GAP_MS) 1 else taps[0] + 1
            lastTap[0] = now
            if (taps[0] >= UNLOCK_TAPS) {
                taps[0] = 0
                if (!app.x3pro.settings.SettingsActivity.isAdvancedUnlocked(context)) {
                    app.x3pro.settings.SettingsActivity.setAdvancedUnlocked(context)
                    android.widget.Toast.makeText(context, R.string.set_advanced_unlocked, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Box(contentAlignment = Alignment.Center) {
            // soft halo in the status colour
            Box(Modifier.size(circle * 1.18f).clip(CircleShape).background(ui.color.copy(alpha = 0.07f)))
            Box(
                Modifier
                    .size(circle)
                    .clip(CircleShape)
                    .background(SurfaceCard)
                    .border(3.dp, ui.color.copy(alpha = if (ui.busy) 0.18f else 0.7f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ui.icon, null, tint = ui.color, modifier = Modifier.size(circle * 0.42f))
            }
            if (ui.busy) {
                CircularProgressIndicator(color = ui.color, strokeWidth = 3.dp, modifier = Modifier.size(circle))
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            ui.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            ui.subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = TextLo,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp, start = 12.dp, end = 12.dp),
        )
      }
        if (s.phase != ConnectionPhase.STREAMING) {
            Spacer(Modifier.height(20.dp))
            OutlinedButton(
                onClick = onConnectWireless,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, OutlineSubtle),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextHi),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Icon(IconWifi, null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(10.dp))
                Text(stringResource(R.string.ui_home_or_connect_wifi), fontSize = 15.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

private const val UNLOCK_TAPS = 30
/** A pause longer than this between taps restarts the count. */
private const val TAP_GAP_MS = 1500L

@Composable
private fun statusUi(s: ConnectionSnapshot): StatusUi {
    val car = s.carName ?: stringResource(R.string.ui_status_your_car)
    if (s.link == CarLink.WIRELESS) {
        return when (s.wireless) {
            WirelessPhase.SEARCHING -> StatusUi(stringResource(R.string.ui_status_searching, car), stringResource(R.string.ui_status_searching_sub), TextHi, IconWifi, true)
            WirelessPhase.CONNECTING -> StatusUi(stringResource(R.string.ui_status_connecting, car), stringResource(R.string.ui_status_over_wifi_direct), TextHi, IconWifi, true)
            WirelessPhase.RECONNECTING -> StatusUi(stringResource(R.string.ui_status_reconnecting_to, car), stringResource(R.string.ui_status_link_dropped), Caution, IconWifi, true)
            WirelessPhase.NOT_FOUND -> StatusUi(stringResource(R.string.ui_status_not_found, car), stringResource(R.string.ui_status_not_found_sub), Caution, IconError, false)
            WirelessPhase.FAILED -> StatusUi(stringResource(R.string.ui_status_failed), stringResource(R.string.ui_status_failed_sub), Danger, IconError, false)
            WirelessPhase.WIFI_OFF -> StatusUi(stringResource(R.string.ui_status_wifi_off), stringResource(R.string.ui_status_wifi_off_sub), Caution, IconError, false)
            WirelessPhase.IDLE -> if (s.phase == ConnectionPhase.STREAMING)
                StatusUi(stringResource(R.string.ui_status_connected), stringResource(R.string.ui_status_connected_wireless, car), Positive, IconCheckCircle, false)
            else StatusUi(stringResource(R.string.ui_status_connecting, car), stringResource(R.string.ui_status_over_wifi_direct), TextHi, IconWifi, true)
        }
    }
    return when (s.phase) {
        ConnectionPhase.STREAMING -> StatusUi(stringResource(R.string.ui_status_connected), stringResource(R.string.ui_status_connected_usb), Positive, IconCheckCircle, false)
        ConnectionPhase.ATTACHED -> StatusUi(stringResource(R.string.ui_status_cable_attached), stringResource(R.string.ui_status_starting_session), TextHi, IconCar, true)
        ConnectionPhase.RECONNECTING -> StatusUi(stringResource(R.string.ui_status_reconnecting), stringResource(R.string.ui_status_attempt, s.reconnectAttempts), Caution, IconCar, true)
        ConnectionPhase.SNIFFING -> StatusUi(stringResource(R.string.ui_status_diagnostic), stringResource(R.string.ui_status_bytes, s.bytesRead), TextHi, IconDiagnostics, true)
        ConnectionPhase.ERROR -> StatusUi(stringResource(R.string.ui_status_not_connected), s.lastError ?: stringResource(R.string.ui_status_error_generic), Danger, IconError, false)
        ConnectionPhase.DISCONNECTED -> StatusUi(stringResource(R.string.ui_status_not_connected), stringResource(R.string.ui_status_disconnected_sub), TextLo, IconPowerOff, false)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.bodyMedium,
        color = TextLo,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
    )
}

@Composable
private fun ToolRow(icon: ImageVector, title: String, onClick: () -> Unit, subtitle: String? = null) {
    androidx.compose.material3.Surface(onClick = onClick, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = TextLo, modifier = Modifier.size(22.dp))
            Spacer(Modifier.size(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextLo, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Icon(IconArrowRight, null, tint = TextLo)
        }
    }
}
