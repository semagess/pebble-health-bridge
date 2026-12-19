package de.gessm.healthbridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import de.gessm.healthbridge.core.AppState
import de.gessm.healthbridge.core.Automation
import de.gessm.healthbridge.core.BridgeEngine
import de.gessm.healthbridge.data.BridgeDb
import de.gessm.healthbridge.health.SyncWorker
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * Receives entries from automation apps. Any app can send this broadcast, so every entry needs
 * the key of an automation that was created in Health Bridge.
 */
class AutomationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Automation.ACTION) return
        val bundle = intent.extras ?: return
        @Suppress("DEPRECATION") // values may be strings or numbers, depending on the sending app
        val extras = bundle.keySet().associateWith { bundle.get(it)?.toString().orEmpty() }
        val app = context.applicationContext
        val pending = goAsync()
        thread {
            try {
                handle(app, extras)
            } catch (e: Exception) {
                Log.w(TAG, "Automation entry ignored", e)
            } finally {
                pending.finish()
            }
        }
    }

    private fun handle(context: Context, extras: Map<String, String>) {
        val db = BridgeDb.get(context)
        val source = db.sourceForKey(extras["key"]?.trim().orEmpty())
        if (source == null) {
            Log.w(TAG, "Unknown key, entry ignored")
            return
        }
        val item = Automation.toItem(extras, System.currentTimeMillis() / 1000, random.nextInt())
        val result = BridgeEngine(db).ingest(source, "automation", item)
        if (result.appState == AppState.ALLOWED && result.stored > 0) SyncWorker.enqueue(context)
    }

    private companion object {
        const val TAG = "HealthBridge"
        val random = SecureRandom()
    }
}
