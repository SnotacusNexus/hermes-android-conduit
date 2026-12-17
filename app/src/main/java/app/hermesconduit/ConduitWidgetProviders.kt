package app.hermesconduit

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.roundToInt

/** Base for the four cache-backed RemoteViews widgets: paint from cache, refresh in background. */
abstract class ConduitAsyncWidgetProvider : AppWidgetProvider() {
    protected abstract val componentClass: Class<*>
    protected abstract suspend fun refreshData(context: Context)
    protected abstract fun buildViews(context: Context): RemoteViews

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        paint(context, appWidgetManager, appWidgetIds)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(12_000) { refreshData(context.applicationContext) }
                val app = context.applicationContext
                val mgr = AppWidgetManager.getInstance(app)
                paint(app, mgr, mgr.getAppWidgetIds(ComponentName(app, componentClass)))
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }

    private fun paint(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        try {
            val views = buildViews(context)
            for (id in ids) mgr.updateAppWidget(id, views)
        } catch (_: Exception) {
        }
    }

    fun refreshViews(context: Context) {
        try {
            val app = context.applicationContext
            val mgr = AppWidgetManager.getInstance(app)
            paint(app, mgr, mgr.getAppWidgetIds(ComponentName(app, componentClass)))
        } catch (_: Exception) {
        }
    }
}

class PulseWidgetProvider : ConduitAsyncWidgetProvider() {
    override val componentClass: Class<*> = PulseWidgetProvider::class.java
    override suspend fun refreshData(context: Context) = WidgetUpdater.refreshPulse(context)
    override fun buildViews(context: Context): RemoteViews = WidgetRender.pulseViews(context)

    companion object {
        fun refresh(context: Context) {
            val app = context.applicationContext
            val mgr = AppWidgetManager.getInstance(app)
            val ids = mgr.getAppWidgetIds(ComponentName(app, PulseWidgetProvider::class.java))
            if (ids.isEmpty()) return
            try {
                val v = WidgetRender.pulseViews(app)
                for (id in ids) mgr.updateAppWidget(id, v)
            } catch (_: Exception) {
            }
        }
    }
}

class InboxWidgetProvider : ConduitAsyncWidgetProvider() {
    override val componentClass: Class<*> = InboxWidgetProvider::class.java
    override suspend fun refreshData(context: Context) = WidgetUpdater.refreshInbox(context)
    override fun buildViews(context: Context): RemoteViews = WidgetRender.inboxViews(context)

    companion object {
        fun refresh(context: Context) {
            val app = context.applicationContext
            val mgr = AppWidgetManager.getInstance(app)
            val ids = mgr.getAppWidgetIds(ComponentName(app, InboxWidgetProvider::class.java))
            if (ids.isEmpty()) return
            try {
                val v = WidgetRender.inboxViews(app)
                for (id in ids) mgr.updateAppWidget(id, v)
            } catch (_: Exception) {
            }
        }
    }
}

class BotsWidgetProvider : ConduitAsyncWidgetProvider() {
    override val componentClass: Class<*> = BotsWidgetProvider::class.java
    override suspend fun refreshData(context: Context) = WidgetUpdater.refreshBots(context)
    override fun buildViews(context: Context): RemoteViews = WidgetRender.botsViews(context)

    companion object {
        fun refresh(context: Context) {
            val app = context.applicationContext
            val mgr = AppWidgetManager.getInstance(app)
            val ids = mgr.getAppWidgetIds(ComponentName(app, BotsWidgetProvider::class.java))
            if (ids.isEmpty()) return
            try {
                val v = WidgetRender.botsViews(app)
                for (id in ids) mgr.updateAppWidget(id, v)
            } catch (_: Exception) {
            }
        }
    }
}

class PlanLimitsWidgetProvider : ConduitAsyncWidgetProvider() {
    override val componentClass: Class<*> = PlanLimitsWidgetProvider::class.java
    override suspend fun refreshData(context: Context) = WidgetUpdater.refreshPlan(context)
    override fun buildViews(context: Context): RemoteViews = WidgetRender.planViews(context)

    companion object {
        fun refresh(context: Context) {
            val app = context.applicationContext
            val mgr = AppWidgetManager.getInstance(app)
            val ids = mgr.getAppWidgetIds(ComponentName(app, PlanLimitsWidgetProvider::class.java))
            if (ids.isEmpty()) return
            try {
                val v = WidgetRender.planViews(app)
                for (id in ids) mgr.updateAppWidget(id, v)
            } catch (_: Exception) {
            }
        }
    }
}

object WidgetRender {
    private const val PKG = "app.hermesconduit"
    const val ACTION_OPEN_PULSE = "app.hermesconduit.OPEN_PULSE"

    private val BOT_BGS = intArrayOf(
        R.drawable.widget_bot_bg_0, R.drawable.widget_bot_bg_1, R.drawable.widget_bot_bg_2, R.drawable.widget_bot_bg_3,
        R.drawable.widget_bot_bg_4, R.drawable.widget_bot_bg_5, R.drawable.widget_bot_bg_6, R.drawable.widget_bot_bg_7,
    )
    private val BOT_FACES = intArrayOf(
        R.id.widget_bot_face_0, R.id.widget_bot_face_1, R.id.widget_bot_face_2, R.id.widget_bot_face_3,
        R.id.widget_bot_face_4, R.id.widget_bot_face_5, R.id.widget_bot_face_6, R.id.widget_bot_face_7,
    )
    private val BOT_NAMES = intArrayOf(
        R.id.widget_bot_name_0, R.id.widget_bot_name_1, R.id.widget_bot_name_2, R.id.widget_bot_name_3,
        R.id.widget_bot_name_4, R.id.widget_bot_name_5, R.id.widget_bot_name_6, R.id.widget_bot_name_7,
    )

    // -------------------------------------------------------------- intents

    private fun openPulseIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 100,
            Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_PULSE
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun openAppIntent(context: Context, code: Int): PendingIntent =
        PendingIntent.getActivity(
            context, code,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun actionIntent(context: Context, code: Int, action: String, widget: String, cardId: Int = 0): PendingIntent {
        val i = Intent(context, WidgetActionReceiver::class.java).apply {
            this.action = action
            putExtra(WidgetActionReceiver.EXTRA_WIDGET, widget)
            if (cardId != 0) putExtra(WidgetActionReceiver.EXTRA_CARD, cardId)
        }
        return PendingIntent.getBroadcast(
            context, code, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    // -------------------------------------------------------------- pulse

    fun pulseViews(context: Context): RemoteViews {
        val v = RemoteViews(PKG, R.layout.widget_pulse)
        val data = WidgetCache.loadPulse(context)
        v.setOnClickPendingIntent(R.id.widget_root, openPulseIntent(context))
        v.setOnClickPendingIntent(R.id.widget_refresh, actionIntent(context, 103, WidgetActionReceiver.ACTION_REFRESH, WidgetActionReceiver.WIDGET_PULSE))

        if (data.hasCard) {
            v.setViewVisibility(R.id.widget_pulse_heading, View.VISIBLE)
            v.setTextViewText(R.id.widget_pulse_heading, data.heading)
            v.setTextViewText(R.id.widget_pulse_title, data.title)
            val s = data.sentence
            if (s.isNotBlank()) {
                v.setViewVisibility(R.id.widget_pulse_sentence, View.VISIBLE)
                v.setTextViewText(R.id.widget_pulse_sentence, s)
            } else {
                v.setViewVisibility(R.id.widget_pulse_sentence, View.GONE)
            }
            v.setViewVisibility(R.id.widget_pulse_actions, View.VISIBLE)
            v.setViewVisibility(R.id.widget_pulse_done, if (data.canDone) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.widget_pulse_dismiss, if (data.canDismiss) View.VISIBLE else View.GONE)
            if (data.canDone) {
                v.setOnClickPendingIntent(
                    R.id.widget_pulse_done,
                    actionIntent(context, 101, WidgetActionReceiver.ACTION_PULSE_DONE, WidgetActionReceiver.WIDGET_PULSE, data.cardId),
                )
            }
            if (data.canDismiss) {
                v.setOnClickPendingIntent(
                    R.id.widget_pulse_dismiss,
                    actionIntent(context, 102, WidgetActionReceiver.ACTION_PULSE_DISMISS, WidgetActionReceiver.WIDGET_PULSE, data.cardId),
                )
            }
        } else {
            v.setViewVisibility(R.id.widget_pulse_heading, View.GONE)
            v.setTextViewText(R.id.widget_pulse_title, data.emptyText)
            v.setViewVisibility(R.id.widget_pulse_sentence, View.GONE)
            v.setViewVisibility(R.id.widget_pulse_actions, View.GONE)
        }
        return v
    }

    // -------------------------------------------------------------- inbox

    fun inboxViews(context: Context): RemoteViews {
        val v = RemoteViews(PKG, R.layout.widget_inbox)
        val data = WidgetCache.loadInbox(context)
        v.setOnClickPendingIntent(R.id.widget_root, openAppIntent(context, 105))
        v.setOnClickPendingIntent(R.id.widget_refresh, actionIntent(context, 106, WidgetActionReceiver.ACTION_REFRESH, WidgetActionReceiver.WIDGET_INBOX))

        val hasReports = data.unread > 0 && data.titles.isNotEmpty()
        if (data.unread > 0) {
            v.setTextViewText(R.id.widget_inbox_count, "${data.unread} unread")
        } else {
            v.setTextViewText(R.id.widget_inbox_count, "")
        }
        if (hasReports) {
            v.setViewVisibility(R.id.widget_inbox_empty, View.GONE)
            val lineIds = intArrayOf(R.id.widget_inbox_line1, R.id.widget_inbox_line2, R.id.widget_inbox_line3)
            for (i in lineIds.indices) {
                if (i < data.titles.size) {
                    v.setViewVisibility(lineIds[i], View.VISIBLE)
                    v.setTextViewText(lineIds[i], data.titles[i])
                } else {
                    v.setViewVisibility(lineIds[i], View.GONE)
                }
            }
        } else {
            v.setViewVisibility(R.id.widget_inbox_line1, View.GONE)
            v.setViewVisibility(R.id.widget_inbox_line2, View.GONE)
            v.setViewVisibility(R.id.widget_inbox_line3, View.GONE)
            v.setViewVisibility(R.id.widget_inbox_empty, View.VISIBLE)
            v.setTextViewText(
                R.id.widget_inbox_empty,
                if (data.unread > 0) "${data.unread} unread" else data.emptyText,
            )
        }
        if (data.canReadAll) {
            v.setViewVisibility(R.id.widget_inbox_actions, View.VISIBLE)
            v.setOnClickPendingIntent(
                R.id.widget_inbox_read_all,
                actionIntent(context, 104, WidgetActionReceiver.ACTION_INBOX_READ_ALL, WidgetActionReceiver.WIDGET_INBOX),
            )
        } else {
            v.setViewVisibility(R.id.widget_inbox_actions, View.GONE)
        }
        return v
    }

    // -------------------------------------------------------------- bots

    fun botsViews(context: Context): RemoteViews {
        val v = RemoteViews(PKG, R.layout.widget_bots)
        val data = WidgetCache.loadBots(context)
        val open = openAppIntent(context, 107)
        v.setOnClickPendingIntent(R.id.widget_root, open)
        v.setOnClickPendingIntent(R.id.widget_refresh, actionIntent(context, 108, WidgetActionReceiver.ACTION_REFRESH, WidgetActionReceiver.WIDGET_BOTS))

        if (data.bots.isEmpty()) {
            v.setViewVisibility(R.id.widget_bots_empty, View.VISIBLE)
            v.setTextViewText(R.id.widget_bots_empty, data.emptyText)
            v.setViewVisibility(R.id.widget_bots_row1, View.GONE)
            v.setViewVisibility(R.id.widget_bots_row2, View.GONE)
            return v
        }
        v.setViewVisibility(R.id.widget_bots_empty, View.GONE)
        v.setViewVisibility(R.id.widget_bots_row1, View.VISIBLE)
        v.setViewVisibility(R.id.widget_bots_row2, if (data.bots.size > 4) View.VISIBLE else View.GONE)
        for (i in 0 until 8) {
            if (i < data.bots.size) {
                val bot = data.bots[i]
                val color = bot.color.trim().lowercase(Locale.US)
                val idx = (0 until 8).firstOrNull { hexOf(it).equals(color, ignoreCase = true) }
                    ?: ((bot.name.hashCode() and 0x7fffffff) % 8)
                v.setViewVisibility(BOT_FACES[i], View.VISIBLE)
                v.setTextViewText(BOT_FACES[i], bot.initial)
                v.setInt(BOT_FACES[i], "setBackgroundResource", BOT_BGS[idx])
                v.setViewVisibility(BOT_NAMES[i], View.VISIBLE)
                v.setTextViewText(BOT_NAMES[i], bot.label.take(14))
                v.setOnClickPendingIntent(BOT_FACES[i], open)
                v.setOnClickPendingIntent(BOT_NAMES[i], open)
            } else {
                v.setViewVisibility(BOT_FACES[i], View.GONE)
                v.setViewVisibility(BOT_NAMES[i], View.GONE)
            }
        }
        return v
    }

    private fun hexOf(i: Int): String = when (i) {
        0 -> "#5b8def"
        1 -> "#e07a5f"
        2 -> "#3d9970"
        3 -> "#c77dff"
        4 -> "#e6a23c"
        5 -> "#2ec4b6"
        6 -> "#ef476f"
        else -> "#7c8db5"
    }

    // -------------------------------------------------------------- plan limits

    fun planViews(context: Context): RemoteViews {
        val v = RemoteViews(PKG, R.layout.widget_plan)
        val data = WidgetCache.loadPlan(context)
        v.setOnClickPendingIntent(R.id.widget_root, openAppIntent(context, 109))
        v.setOnClickPendingIntent(R.id.widget_refresh, actionIntent(context, 110, WidgetActionReceiver.ACTION_REFRESH, WidgetActionReceiver.WIDGET_PLAN))

        val p1 = data.providers.getOrNull(0)
        val p2 = data.providers.getOrNull(1)
        if (p1 == null) {
            v.setViewVisibility(R.id.widget_plan_empty, View.VISIBLE)
            v.setTextViewText(R.id.widget_plan_empty, data.emptyText)
            for (id in intArrayOf(
                R.id.widget_plan_p1, R.id.widget_plan_l1, R.id.widget_plan_bar1, R.id.widget_plan_l2, R.id.widget_plan_bar2,
                R.id.widget_plan_p2, R.id.widget_plan_l3, R.id.widget_plan_bar3, R.id.widget_plan_l4, R.id.widget_plan_bar4,
            )) v.setViewVisibility(id, View.GONE)
            return v
        }
        v.setViewVisibility(R.id.widget_plan_empty, View.GONE)

        fun providerTitle(p: PlanProvider): String = buildString {
            append(p.title)
            if (p.account.isNotBlank()) append(" · ").append(p.account)
            if (p.isLimited) append(" · Limited")
        }

        v.setViewVisibility(R.id.widget_plan_p1, View.VISIBLE)
        v.setTextViewText(R.id.widget_plan_p1, providerTitle(p1))
        bindWindow(v, p1.windows.getOrNull(0), R.id.widget_plan_l1, R.id.widget_plan_bar1)
        bindWindow(v, p1.windows.getOrNull(1), R.id.widget_plan_l2, R.id.widget_plan_bar2)

        if (p2 != null) {
            v.setViewVisibility(R.id.widget_plan_p2, View.VISIBLE)
            v.setTextViewText(R.id.widget_plan_p2, providerTitle(p2))
            bindWindow(v, p2.windows.getOrNull(0), R.id.widget_plan_l3, R.id.widget_plan_bar3)
            bindWindow(v, p2.windows.getOrNull(1), R.id.widget_plan_l4, R.id.widget_plan_bar4)
        } else {
            v.setViewVisibility(R.id.widget_plan_p2, View.GONE)
            v.setViewVisibility(R.id.widget_plan_l3, View.GONE)
            v.setViewVisibility(R.id.widget_plan_bar3, View.GONE)
            v.setViewVisibility(R.id.widget_plan_l4, View.GONE)
            v.setViewVisibility(R.id.widget_plan_bar4, View.GONE)
        }
        return v
    }

    private fun bindWindow(v: RemoteViews, w: PlanWindow?, labelId: Int, barId: Int) {
        if (w == null) {
            v.setViewVisibility(labelId, View.GONE)
            v.setViewVisibility(barId, View.GONE)
            return
        }
        val pct = w.usedPercent.coerceIn(0.0, 100.0)
        val pctText = if (pct > 0 && pct < 10) String.format(Locale.US, "%.1f%%", pct) else "${pct.roundToInt()}%"
        val reset = w.resetsAt?.let { resetText(it) } ?: ""
        val text = buildString {
            append(w.label)
            append(" · ")
            append(pctText)
            append(" used")
            if (reset.isNotEmpty()) append(" · ").append(reset)
        }
        v.setViewVisibility(labelId, View.VISIBLE)
        v.setTextViewText(labelId, text)
        v.setViewVisibility(barId, View.VISIBLE)
        v.setProgressBar(barId, 100, pct.roundToInt().coerceIn(0, 100), false)
    }

    private fun resetText(epoch: Double): String {
        val now = System.currentTimeMillis() / 1000.0
        val diff = epoch - now
        if (diff <= 0) return ""
        val mins = (diff / 60).toLong()
        return when {
            mins < 60 -> "resets in ${mins}m"
            mins < 24 * 60 -> "resets in ${mins / 60}h"
            else -> "resets in ${mins / (24 * 60)}d"
        }
    }
}
