package de.smartalb.nostrradio

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.nostrdevkit.sdk.Client
import org.nostrdevkit.sdk.EventBuilder
import org.nostrdevkit.sdk.Keys
import org.nostrdevkit.sdk.Kind
import org.nostrdevkit.sdk.PublicKey
import org.nostrdevkit.sdk.RelayUrl
import org.nostrdevkit.sdk.Tag
import org.nostrdevkit.sdk.nip59MakeGiftWrap
import java.time.Duration

class RadioWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (widgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(widgetId, buildViews(context, context.getString(R.string.widget_ready)))
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val command = when (intent.action) {
            ACTION_START -> "start"
            ACTION_STOP -> "stop"
            ACTION_QUIETER -> "quieter"
            ACTION_LOUDER -> "louder"
            else -> return
        }

        val pendingResult = goAsync()
        updateAllWidgets(context, context.getString(R.string.widget_sending))

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val statusText = sendOneShotRadioCommand(context, command)
                updateAllWidgets(context, statusText)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun sendOneShotRadioCommand(context: Context, subCommand: String): String {
        val prefs = RadioPrefs(context.applicationContext)
        val nsec = prefs.appNsec
        val botNpub = prefs.botNpub
        if (nsec.isBlank() || botNpub.isBlank()) {
            return context.getString(R.string.widget_not_configured)
        }

        val keys = try {
            Keys.parse(nsec)
        } catch (_: Exception) {
            return context.getString(R.string.widget_not_configured)
        }
        val botPk = try {
            PublicKey.parse(botNpub)
        } catch (_: Exception) {
            return context.getString(R.string.widget_not_configured)
        }

        val client = Client()
        return try {
            for (url in prefs.relayList()) {
                try {
                    client.addRelay(RelayUrl.parse(url))
                } catch (_: Exception) {
                }
            }
            client.connect(Duration.ofSeconds(5))
            val rumor = EventBuilder(Kind(14u), "radio $subCommand")
                .tags(listOf(Tag.publicKey(botPk)))
                .finalizeUnsigned(keys.publicKey())
            val gw = nip59MakeGiftWrap(keys, botPk, rumor)
            val out = client.sendEvent(gw, okTimeout = Duration.ofSeconds(6))
            if (out.success.isNotEmpty()) {
                val label = when (subCommand) {
                    "start" -> context.getString(R.string.action_start)
                    "stop" -> context.getString(R.string.action_stop)
                    "quieter" -> "−5%"
                    "louder" -> "+5%"
                    else -> subCommand
                }
                context.getString(R.string.widget_sent, label)
            } else {
                context.getString(R.string.widget_failed)
            }
        } catch (_: Exception) {
            context.getString(R.string.widget_failed)
        } finally {
            try {
                client.shutdown()
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun updateAllWidgets(context: Context, statusText: String) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, RadioWidgetProvider::class.java))
        for (id in ids) {
            manager.updateAppWidget(id, buildViews(context, statusText))
        }
    }

    private fun buildViews(context: Context, statusText: String): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_nostr_radio)
        views.setTextViewText(R.id.widget_status, statusText)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.widget_header, openPending)

        views.setOnClickPendingIntent(R.id.widget_btn_start, actionPendingIntent(context, ACTION_START, 1))
        views.setOnClickPendingIntent(R.id.widget_btn_stop, actionPendingIntent(context, ACTION_STOP, 2))
        views.setOnClickPendingIntent(R.id.widget_btn_quieter, actionPendingIntent(context, ACTION_QUIETER, 3))
        views.setOnClickPendingIntent(R.id.widget_btn_louder, actionPendingIntent(context, ACTION_LOUDER, 4))
        return views
    }

    private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, RadioWidgetProvider::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ACTION_START = "de.smartalb.nostrradio.WIDGET_START"
        const val ACTION_STOP = "de.smartalb.nostrradio.WIDGET_STOP"
        const val ACTION_QUIETER = "de.smartalb.nostrradio.WIDGET_QUIETER"
        const val ACTION_LOUDER = "de.smartalb.nostrradio.WIDGET_LOUDER"
    }
}
