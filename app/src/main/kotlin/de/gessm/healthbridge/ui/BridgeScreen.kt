package de.gessm.healthbridge.ui

import android.os.Build
import android.text.format.DateUtils
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.gessm.healthbridge.R
import de.gessm.healthbridge.core.AppState
import de.gessm.healthbridge.core.Entry
import de.gessm.healthbridge.core.EntryState
import de.gessm.healthbridge.core.HealthType
import de.gessm.healthbridge.data.WatchappRow
import java.text.NumberFormat

enum class HealthConnectStatus { AVAILABLE, NEEDS_UPDATE, UNAVAILABLE }

data class UiState(
    val loaded: Boolean = false,
    val healthConnect: HealthConnectStatus = HealthConnectStatus.AVAILABLE,
    val missingPermissions: Int = 0,
    val pebbleApp: String? = null,
    val notifications: Boolean = true,
    val hydrationToday: Long = 0,
    val apps: List<WatchappRow> = emptyList(),
    val recent: List<Entry> = emptyList(),
)

interface BridgeActions {
    fun grantHealthPermissions()
    fun allowNotifications()
    fun openHealthConnect()
    fun installHealthConnect()
    fun setAppAllowed(uuid: String, allowed: Boolean)
    fun sendTest(remove: Boolean)
    fun createAutomation(name: String)
    fun showKey(uuid: String)
    fun hideKey()
    fun copy(text: String)
}

/** An automation key that is being shown: name of the automation and its key. */
data class ShownKey(val name: String, val key: String)

@Composable
fun BridgeTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
fun BridgeScreen(ui: UiState, shownKey: ShownKey?, actions: BridgeActions) {
    var naming by rememberSaveable { mutableStateOf(false) }
    if (naming) NameDialog(onDone = { naming = false }, actions = actions)
    if (shownKey != null) KeyDialog(shownKey, actions)
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val direction = LocalLayoutDirection.current
    Surface(Modifier.fillMaxSize()) {
        if (!ui.loaded) return@Surface
        LazyColumn(
            contentPadding = PaddingValues(
                start = insets.calculateLeftPadding(direction) + 16.dp,
                end = insets.calculateRightPadding(direction) + 16.dp,
                top = insets.calculateTopPadding() + 16.dp,
                bottom = insets.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Today(ui.hydrationToday) }
            setupSteps(ui, actions).forEach { step -> item { SetupCard(step) } }
            item { SectionTitle(stringResource(R.string.sources)) }
            if (ui.apps.isEmpty()) {
                item { Text(stringResource(R.string.no_sources), style = MaterialTheme.typography.bodyMedium) }
            }
            items(ui.apps, key = { it.uuid }) { WatchappCard(it, actions) }
            item {
                OutlinedButton(onClick = { naming = true }) { Text(stringResource(R.string.add_automation)) }
            }
            item { SectionTitle(stringResource(R.string.recent)) }
            if (ui.recent.isEmpty()) {
                item { Text(stringResource(R.string.no_entries), style = MaterialTheme.typography.bodyMedium) }
            }
            items(ui.recent, key = { it.id }) { EntryRow(it, ui.apps) }
            item { Footer(actions) }
        }
    }
}

@Composable
private fun Today(ml: Long) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(stringResource(R.string.water_today), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.amount_ml, NumberFormat.getIntegerInstance().format(ml)),
            style = MaterialTheme.typography.displayMedium,
        )
    }
}

private class SetupStep(val title: Int, val text: Int, val button: Int?, val onClick: () -> Unit)

/** Only what is still missing. Nothing is shown once everything works. */
private fun setupSteps(ui: UiState, actions: BridgeActions): List<SetupStep> = buildList {
    when (ui.healthConnect) {
        HealthConnectStatus.UNAVAILABLE -> add(
            SetupStep(R.string.hc_missing, R.string.hc_missing_text, R.string.install, actions::installHealthConnect),
        )
        HealthConnectStatus.NEEDS_UPDATE -> add(
            SetupStep(R.string.hc_update, R.string.hc_update_text, R.string.update, actions::installHealthConnect),
        )
        HealthConnectStatus.AVAILABLE -> if (ui.missingPermissions > 0) {
            add(
                SetupStep(
                    R.string.hc_permission, R.string.hc_permission_text, R.string.grant,
                    actions::grantHealthPermissions,
                ),
            )
        }
    }
    // Not needed by people who only use automations.
    if (ui.pebbleApp == null && ui.apps.none { it.isAutomation }) {
        add(SetupStep(R.string.pebble_missing, R.string.pebble_missing_text, null) {})
    }
    if (!ui.notifications) {
        add(SetupStep(R.string.notify, R.string.notify_text, R.string.grant, actions::allowNotifications))
    }
}

@Composable
private fun SetupCard(step: SetupStep) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(step.title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(step.text), style = MaterialTheme.typography.bodyMedium)
            if (step.button != null) Button(onClick = step.onClick) { Text(stringResource(step.button)) }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        Modifier.padding(top = 16.dp),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun WatchappCard(app: WatchappRow, actions: BridgeActions) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(app.label(), style = MaterialTheme.typography.titleMedium)
                    val status = when (app.state) {
                        AppState.WAITING -> stringResource(R.string.app_waiting)
                        AppState.ALLOWED -> stringResource(R.string.app_allowed, app.entries)
                        AppState.BLOCKED -> stringResource(R.string.app_blocked)
                    }
                    Text(
                        if (app.isAutomation) "${stringResource(R.string.automation_kind)} · $status" else status,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (app.state != AppState.WAITING) {
                    Switch(
                        checked = app.state == AppState.ALLOWED,
                        onCheckedChange = { actions.setAppAllowed(app.uuid, it) },
                    )
                }
            }
            if (app.isAutomation) {
                TextButton(onClick = { actions.showKey(app.uuid) }) { Text(stringResource(R.string.copy_key)) }
            }
            if (app.state == AppState.WAITING) {
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { actions.setAppAllowed(app.uuid, true) }) {
                        Text(stringResource(R.string.allow))
                    }
                    OutlinedButton(onClick = { actions.setAppAllowed(app.uuid, false) }) {
                        Text(stringResource(R.string.block))
                    }
                }
            }
        }
    }
}

private fun WatchappRow.label() = name ?: uuid.take(8)

@Composable
private fun NameDialog(onDone: () -> Unit, actions: BridgeActions) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.add_automation)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                label = { Text(stringResource(R.string.automation_name)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    actions.createAutomation(name.trim())
                    onDone()
                },
            ) { Text(stringResource(R.string.create)) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun KeyDialog(shown: ShownKey, actions: BridgeActions) {
    AlertDialog(
        onDismissRequest = actions::hideKey,
        title = { Text(stringResource(R.string.key_title, shown.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(shown.key, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.automation_help), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = { actions.copy(shown.key) }) { Text(stringResource(R.string.copy_key)) }
        },
        dismissButton = { TextButton(onClick = actions::hideKey) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
private fun EntryRow(entry: Entry, apps: List<WatchappRow>) {
    val context = LocalContext.current
    val app = apps.firstOrNull { it.uuid == entry.appUuid }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(entryTitle(entry), Modifier.weight(1f))
            Text(
                DateUtils.formatDateTime(
                    context, entry.endSec * 1000,
                    DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val failed = entry.state == EntryState.FAILED
        Text(
            "${app?.label() ?: entry.appUuid.take(8)}: ${stateText(entry, app?.state)}",
            Modifier.padding(bottom = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider()
    }
}

@Composable
private fun entryTitle(entry: Entry): String {
    val type = HealthType.fromCode(entry.typeCode)
        ?: return stringResource(R.string.unknown_type, entry.typeCode)
    val name = stringResource(type.label())
    return "$name ${if (entry.subtract) "−" else ""}${type.format(entry)}".trim()
}

@Composable
private fun stateText(entry: Entry, app: AppState?): String = when (entry.state) {
    EntryState.FAILED -> entry.error ?: stringResource(R.string.state_failed)
    EntryState.SYNCED -> stringResource(R.string.state_synced)
    EntryState.DONE -> stringResource(if (entry.subtract) R.string.state_correction else R.string.state_removed)
    EntryState.PENDING_WRITE, EntryState.PENDING_DELETE ->
        stringResource(if (app == AppState.WAITING) R.string.state_needs_approval else R.string.state_pending)
}

@Composable
private fun Footer(actions: BridgeActions) {
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.google_health_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.google_health_text), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = actions::openHealthConnect) { Text(stringResource(R.string.open_hc)) }
        Text(stringResource(R.string.test_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.test_text), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { actions.sendTest(remove = false) }) { Text(stringResource(R.string.test_add)) }
        TextButton(onClick = { actions.sendTest(remove = true) }) { Text(stringResource(R.string.test_remove)) }
    }
}
