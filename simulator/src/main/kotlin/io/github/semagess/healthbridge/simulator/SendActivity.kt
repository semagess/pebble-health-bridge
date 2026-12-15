package io.github.semagess.healthbridge.simulator

import android.app.Activity
import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import io.rebble.pebblekit2.common.model.DataLogSession
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import io.rebble.pebblekit2.common.model.WatchIdentifier
import io.rebble.pebblekit2.server.DefaultPebbleListenerConnector
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.time.Instant

/**
 * Sends protocol items to the bridge the way the Pebble app does:
 * adb shell am start -n io.github.semagess.healthbridge.simulator/.SendActivity --es data HEX [--es uuid UUID] [--ez message true]
 */
class SendActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent.getStringExtra("data").orEmpty().chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val app = UUID.fromString(intent.getStringExtra("uuid") ?: "0d791d89-bfef-4989-a402-6e5737263d1c")
        val asMessage = intent.getBooleanExtra("message", false)
        val watch = WatchIdentifier("SIMULATOR")
        MainScope().launch {
            val connector = DefaultPebbleListenerConnector(applicationContext, listOf("io.github.semagess.healthbridge"))
            val result = if (asMessage) {
                connector.sendOnMessageReceived(app, mapOf(TAG.toUInt() to PebbleDictionaryItem.Bytes(data)), watch)
            } else {
                val session = DataLogSession(TAG, Instant.fromEpochSeconds(System.currentTimeMillis() / 1000), 24)
                connector.sendOnDataLogReceived(app, session, data, 0, watch)
            }
            Log.i("PebbleSimulator", "Result: $result")
            connector.close()
            finish()
        }
    }

    private companion object {
        const val TAG = 0x48425247L
    }
}

/** Only has to exist. The bridge never sends anything to the watch. */
class PebbleAppService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
