package de.gessm.healthbridge

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.widget.Toast
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import de.gessm.healthbridge.core.AppState
import de.gessm.healthbridge.core.BridgeEngine
import de.gessm.healthbridge.core.HealthType
import de.gessm.healthbridge.core.Protocol
import de.gessm.healthbridge.data.BridgeDb
import de.gessm.healthbridge.health.SyncWorker
import de.gessm.healthbridge.ui.BridgeActions
import de.gessm.healthbridge.ui.BridgeScreen
import de.gessm.healthbridge.ui.BridgeTheme
import de.gessm.healthbridge.ui.HealthConnectStatus
import de.gessm.healthbridge.ui.ShownKey
import de.gessm.healthbridge.ui.UiState
import io.rebble.pebblekit2.client.DefaultPebbleAndroidAppPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

class MainActivity : ComponentActivity(), BridgeActions {
    private val state = MutableStateFlow(UiState())
    private val shownKey = MutableStateFlow<ShownKey?>(null)
    private val db by lazy { BridgeDb.get(this) }

    private val requestHealth =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
            SyncWorker.enqueue(this)
            refresh()
        }
    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch { db.changes.collect { load() } }
        setContent {
            val ui by state.collectAsStateWithLifecycle()
            val key by shownKey.collectAsStateWithLifecycle()
            BridgeTheme { BridgeScreen(ui, key, this) }
        }
    }

    override fun onResume() {
        super.onResume()
        // Permissions can change in Health Connect, and earlier attempts may have failed.
        SyncWorker.enqueue(this)
        refresh()
    }

    private fun refresh() {
        lifecycleScope.launch { load() }
    }

    private suspend fun load() {
        state.value = withContext(Dispatchers.IO) {
            val status = when (HealthConnectClient.getSdkStatus(this@MainActivity)) {
                HealthConnectClient.SDK_AVAILABLE -> HealthConnectStatus.AVAILABLE
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectStatus.NEEDS_UPDATE
                else -> HealthConnectStatus.UNAVAILABLE
            }
            val midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
            UiState(
                loaded = true,
                healthConnect = status,
                missingPermissions = if (status == HealthConnectStatus.AVAILABLE) missingPermissions().size else 0,
                pebbleApp = DefaultPebbleAndroidAppPicker.getInstance(this@MainActivity).getCurrentlySelectedApp(),
                notifications = Notifications.canNotify(this@MainActivity),
                hydrationToday = db.sum(HealthType.HYDRATION.code, midnight),
                apps = db.apps(),
                recent = db.recent(50),
            )
        }
    }

    /** Water is always needed. Everything else only once a watchapp has sent it. */
    private suspend fun missingPermissions(): Set<String> {
        val wanted = (db.usedTypeCodes() + HealthType.HYDRATION.code)
            .mapNotNull { HealthType.fromCode(it) }
            .map { SyncWorker.writePermission(it) }
            .toSet()
        val client = HealthConnectClient.getOrCreate(this)
        return wanted - client.permissionController.getGrantedPermissions()
    }

    // --- Actions of the screen ---------------------------------------------------------------

    override fun grantHealthPermissions() {
        lifecycleScope.launch {
            val missing = withContext(Dispatchers.IO) { missingPermissions() }
            if (missing.isNotEmpty()) requestHealth.launch(missing)
        }
    }

    override fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun openHealthConnect() = open(HealthConnectClient.getHealthConnectManageDataIntent(this))

    override fun installHealthConnect() = open(
        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.apps.healthdata")),
    )

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // Nothing on this phone can show it.
        }
    }

    override fun setAppAllowed(uuid: String, allowed: Boolean) {
        lifecycleScope.launch(Dispatchers.IO) {
            db.setAppState(uuid, if (allowed) AppState.ALLOWED else AppState.BLOCKED)
            if (allowed) SyncWorker.enqueue(this@MainActivity)
        }
    }

    /** Runs through the same code as data from the watch, so it checks the whole phone side. */
    override fun sendTest(remove: Boolean) {
        lifecycleScope.launch(Dispatchers.IO) {
            db.touchApp(TEST_APP)
            db.setAppName(TEST_APP, getString(R.string.test_app))
            db.setAppState(TEST_APP, AppState.ALLOWED)
            val now = System.currentTimeMillis() / 1000
            val item = ByteBuffer.allocate(Protocol.ITEM_SIZE).order(ByteOrder.LITTLE_ENDIAN)
                .put(Protocol.VERSION.toByte())
                .put((if (remove) Protocol.OP_SUBTRACT else Protocol.OP_ADD).toByte())
                .putShort(HealthType.HYDRATION.code.toShort())
                .putInt(now.toInt())
                .putInt(0)
                .putInt(TEST_ML)
                .putInt(0)
                .putInt(Random.nextInt())
                .array()
            BridgeEngine(db).ingest(TEST_APP, "phone", item)
            SyncWorker.enqueue(this@MainActivity)
        }
    }

    override fun createAutomation(name: String) {
        val label = name.ifEmpty { getString(R.string.automation_kind) }
        lifecycleScope.launch {
            val key = withContext(Dispatchers.IO) { db.createAutomation(label) }
            shownKey.value = ShownKey(label, key)
        }
    }

    override fun showKey(uuid: String) {
        lifecycleScope.launch {
            val key = withContext(Dispatchers.IO) { db.keyFor(uuid) } ?: return@launch
            shownKey.value = ShownKey(db.appName(uuid) ?: uuid, key)
        }
    }

    override fun hideKey() {
        shownKey.value = null
    }

    override fun copy(text: String) {
        val clip = ClipData.newPlainText(getString(R.string.copy_key), text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Keeps the key out of clipboard previews. Android shows its own confirmation.
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, R.string.key_copied, Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val TEST_APP = "00000000-0000-0000-0000-000000000001"
        const val TEST_ML = 100
    }
}
