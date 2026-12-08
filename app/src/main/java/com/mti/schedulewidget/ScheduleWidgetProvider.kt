package com.mti.schedulewidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.Calendar
import java.util.concurrent.TimeUnit

class ScheduleWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        schedulePeriodicUpdates(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        schedulePeriodicUpdates(context)
        for (widgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, widgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            updateAllWidgets(context)
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.mti.schedulewidget.ACTION_REFRESH"
        private const val WORK_NAME = "mti_schedule_widget_refresh"

        fun schedulePeriodicUpdates(context: Context) {
            val request = PeriodicWorkRequestBuilder<WidgetUpdateWorker>(15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, ScheduleWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            for (id in ids) {
                updateAppWidget(context, manager, id)
            }
        }

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_schedule)

            // Тап по виджету обновляет время и прогресс-бар
            val refreshIntent = Intent(context, ScheduleWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            val refreshPending = PendingIntent.getBroadcast(
                context,
                appWidgetId,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, refreshPending)

            val now = Calendar.getInstance()
            val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
            val schedule = ScheduleData.loadSchedule(context)
            val day = ScheduleData.resolveDay(schedule, now)

            if (day == null) {
                views.setViewVisibility(R.id.content_container, View.GONE)
                views.setViewVisibility(R.id.empty_container, View.VISIBLE)
                appWidgetManager.updateAppWidget(appWidgetId, views)
                return
            }

            views.setViewVisibility(R.id.content_container, View.VISIBLE)
            views.setViewVisibility(R.id.empty_container, View.GONE)

            var heroIdx = 0
            var isLive = false
            var progress = 0
            var rightStatus = ""

            if (day.isToday) {
                var found = false
                for (i in day.items.indices) {
                    val s = ScheduleData.toMin(day.items[i].start)
                    val e = ScheduleData.toMin(day.items[i].end)
                    if (nowMin in s until e) {
                        heroIdx = i
                        isLive = true
                        val span = (e - s).coerceAtLeast(1)
                        progress = (((nowMin - s).toFloat() / span) * 100f).toInt().coerceIn(2, 100)
                        rightStatus = "−${ScheduleData.formatLeft(e - nowMin)}"
                        found = true
                        break
                    }
                    if (nowMin < s) {
                        heroIdx = i
                        rightStatus = "через ${ScheduleData.formatLeft(s - nowMin)}"
                        found = true
                        break
                    }
                }
                if (!found) heroIdx = day.items.lastIndex
            } else {
                heroIdx = 0
                rightStatus = "${day.items.first().start} – ${day.items.last().end}"
            }

            val hero = day.items[heroIdx]
            val upcoming = day.items.drop(heroIdx + 1)
            val isExam = hero.type.equals("экз", ignoreCase = true)

            // 1. Верхняя строка
            val liveVis = if (isLive) View.VISIBLE else View.GONE
            views.setViewVisibility(R.id.live_dot, liveVis)
            views.setViewVisibility(R.id.live_label, liveVis)
            views.setViewVisibility(R.id.live_sep, liveVis)

            views.setTextViewText(R.id.day_label, ScheduleData.formatDayLabel(day.key, now))
            views.setTextViewText(R.id.right_status, rightStatus)
            views.setTextColor(
                R.id.right_status,
                if (isLive) Color.parseColor("#D9FFFFFF") else Color.parseColor("#8CFFFFFF")
            )

            // 2. Главная пара
            views.setTextViewText(R.id.hero_title, ScheduleData.shortName(hero.subject))
            views.setTextViewText(R.id.hero_room, hero.room)
            views.setInt(
                R.id.hero_room,
                "setBackgroundResource",
                if (isExam) R.drawable.pill_exam_bg else R.drawable.pill_bg
            )
            views.setTextColor(
                R.id.hero_room,
                if (isExam) Color.parseColor("#FF453A") else Color.WHITE
            )

            views.setTextViewText(R.id.hero_time, "${hero.start} – ${hero.end}")
            views.setViewVisibility(R.id.hero_exam_badge, if (isExam) View.VISIBLE else View.GONE)

            if (isLive) {
                views.setViewVisibility(R.id.hero_progress, View.VISIBLE)
                views.setProgressBar(R.id.hero_progress, 100, progress, false)
            } else {
                views.setViewVisibility(R.id.hero_progress, View.GONE)
            }

            // 3. Остальные пары дня
            val maxRows = if (isLive) 2 else 3
            val shown = upcoming.take(maxRows)

            val rowIds = intArrayOf(R.id.row_1, R.id.row_2, R.id.row_3)
            val timeIds = intArrayOf(R.id.row_1_time, R.id.row_2_time, R.id.row_3_time)
            val subjIds = intArrayOf(R.id.row_1_subject, R.id.row_2_subject, R.id.row_3_subject)
            val roomIds = intArrayOf(R.id.row_1_room, R.id.row_2_room, R.id.row_3_room)

            if (shown.isNotEmpty()) {
                views.setViewVisibility(R.id.upcoming_block, View.VISIBLE)
                for (i in 0 until 3) {
                    if (i < shown.size) {
                        val item = shown[i]
                        views.setViewVisibility(rowIds[i], View.VISIBLE)
                        views.setTextViewText(timeIds[i], item.start)
                        views.setTextViewText(subjIds[i], ScheduleData.shortName(item.subject))
                        views.setTextViewText(roomIds[i], item.room)
                    } else {
                        views.setViewVisibility(rowIds[i], View.GONE)
                    }
                }
            } else {
                views.setViewVisibility(R.id.upcoming_block, View.GONE)
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
