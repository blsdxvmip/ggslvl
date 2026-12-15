package com.mti.schedulewidget

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class Lesson(
    val start: String,
    val end: String,
    val subject: String,
    val type: String,
    val room: String
)

data class ResolvedDay(
    val key: String,
    val items: List<Lesson>,
    val isToday: Boolean
)

object ScheduleData {
    private const val PREFS_NAME = "mti_schedule_prefs"
    private const val KEY_SCHEDULE_JSON = "schedule_json"
    private const val KEY_UPDATED_AT = "updated_at"
    private const val KEY_LMS_LOGIN = "lms_login"
    private const val KEY_LMS_PASS = "lms_pass"

    const val LMS_URL = "https://lms.mti.moscow/schedule/academ"

    private val SHORT_NAMES = mapOf(
        "Проектирование web-сайтов" to "Web-сайты",
        "Администрирование информационных систем" to "Администрирование ИС",
        "Безопасность операционных систем и баз данных" to "Безопасность ОС и БД",
        "Нейронные сети" to "Нейронные сети",
        "Информационная безопасность и защита информации" to "Инф. безопасность"
    )

    private const val FALLBACK_JSON = """
{
  "2026-12-03": [
    {"start":"10:10","end":"11:40","subject":"Проектирование web-сайтов","type":"лп","room":"205в"},
    {"start":"11:50","end":"13:20","subject":"Администрирование информационных систем","type":"л","room":"404в"},
    {"start":"13:50","end":"15:20","subject":"Администрирование информационных систем","type":"л","room":"304в"},
    {"start":"15:30","end":"17:00","subject":"Безопасность операционных систем и баз данных","type":"лп","room":"203в"}
  ],
  "2026-12-04": [
    {"start":"15:30","end":"17:00","subject":"Нейронные сети","type":"л","room":"404в"},
    {"start":"17:10","end":"18:40","subject":"Нейронные сети","type":"л","room":"404в"}
  ],
  "2026-12-07": [
    {"start":"08:30","end":"10:00","subject":"Информационная безопасность и защита информации","type":"лп","room":"205в"},
    {"start":"10:10","end":"11:40","subject":"Нейронные сети","type":"лп","room":"204в"}
  ],
  "2026-12-08": [
    {"start":"15:30","end":"17:00","subject":"Безопасность операционных систем и баз данных","type":"л","room":"304в"},
    {"start":"17:10","end":"18:40","subject":"Безопасность операционных систем и баз данных","type":"лп","room":"206в"}
  ],
  "2026-12-09": [
    {"start":"10:10","end":"11:40","subject":"Нейронные сети","type":"лп","room":"207в"},
    {"start":"11:50","end":"13:20","subject":"Нейронные сети","type":"л","room":"404в"},
    {"start":"13:50","end":"15:20","subject":"Проектирование web-сайтов","type":"л","room":"404в"}
  ],
  "2026-12-10": [
    {"start":"13:50","end":"15:20","subject":"Безопасность операционных систем и баз данных","type":"лп","room":"203в"},
    {"start":"15:30","end":"17:00","subject":"Безопасность операционных систем и баз данных","type":"лп","room":"206в"}
  ],
  "2026-12-12": [
    {"start":"11:50","end":"13:20","subject":"Информационная безопасность и защита информации","type":"лп","room":"204в"},
    {"start":"13:50","end":"15:20","subject":"Информационная безопасность и защита информации","type":"л","room":"404в"}
  ],
  "2026-12-14": [
    {"start":"15:30","end":"17:00","subject":"Информационная безопасность и защита информации","type":"л","room":"404в"},
    {"start":"17:10","end":"18:40","subject":"Информационная безопасность и защита информации","type":"лп","room":"204в"}
  ],
  "2026-12-15": [
    {"start":"11:50","end":"13:20","subject":"Безопасность операционных систем и баз данных","type":"лп","room":"207в"},
    {"start":"13:50","end":"15:20","subject":"Администрирование информационных систем","type":"лп","room":"203в"},
    {"start":"15:30","end":"17:00","subject":"Безопасность операционных систем и баз данных","type":"л","room":"304в"},
    {"start":"17:10","end":"18:40","subject":"Администрирование информационных систем","type":"лп","room":"203в"}
  ],
  "2026-12-16": [
    {"start":"13:50","end":"15:20","subject":"Проектирование web-сайтов","type":"лп","room":"204в"},
    {"start":"15:30","end":"17:00","subject":"Проектирование web-сайтов","type":"л","room":"305в"},
    {"start":"17:10","end":"18:40","subject":"Нейронные сети","type":"л","room":"404в"}
  ],
  "2026-12-17": [
    {"start":"10:10","end":"11:40","subject":"Администрирование информационных систем","type":"лп","room":"203в"},
    {"start":"11:50","end":"13:20","subject":"Администрирование информационных систем","type":"л","room":"305в"},
    {"start":"13:50","end":"15:20","subject":"Администрирование информационных систем","type":"л","room":"305в"},
    {"start":"15:30","end":"17:00","subject":"Безопасность операционных систем и баз данных","type":"лп","room":"203в"}
  ],
  "2026-12-18": [
    {"start":"11:50","end":"13:20","subject":"Проектирование web-сайтов","type":"лп","room":"205в"},
    {"start":"13:50","end":"15:20","subject":"Проектирование web-сайтов","type":"лп","room":"204в"}
  ],
  "2026-12-21": [
    {"start":"08:30","end":"10:00","subject":"Администрирование информационных систем","type":"лп","room":"203в"},
    {"start":"10:10","end":"11:40","subject":"Администрирование информационных систем","type":"лп","room":"203в"}
  ],
  "2027-01-12": [
    {"start":"10:10","end":"11:40","subject":"Безопасность операционных систем и баз данных","type":"экз","room":"203в"}
  ],
  "2027-01-14": [
    {"start":"10:10","end":"11:40","subject":"Администрирование информационных систем","type":"экз","room":"203в"}
  ],
  "2027-01-18": [
    {"start":"10:10","end":"11:40","subject":"Информационная безопасность и защита информации","type":"экз","room":"209в"}
  ],
  "2027-01-20": [
    {"start":"08:30","end":"10:00","subject":"Нейронные сети","type":"экз","room":"203в"}
  ],
  "2027-01-22": [
    {"start":"10:10","end":"11:40","subject":"Проектирование web-сайтов","type":"экз","room":"205в"}
  ]
}
"""

    fun shortName(subject: String): String = SHORT_NAMES[subject] ?: subject

    fun toMin(hhmm: String): Int {
        val parts = hhmm.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return h * 60 + m
    }

    fun formatLeft(mins: Int): String {
        if (mins < 60) return "${mins}м"
        val h = mins / 60
        val m = mins % 60
        return if (m > 0) "${h}ч ${m}м" else "${h}ч"
    }

    fun dateKey(cal: Calendar): String {
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
    }

    fun formatDayLabel(key: String, now: Calendar): String {
        val parts = key.split("-")
        if (parts.size != 3) return key
        val y = parts[0].toInt()
        val m = parts[1].toInt()
        val d = parts[2].toInt()

        val dt = Calendar.getInstance().apply { set(y, m - 1, d) }
        val weekdays = arrayOf("", "вс", "пн", "вт", "ср", "чт", "пт", "сб")
        val months = arrayOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
        val wd = weekdays[dt.get(Calendar.DAY_OF_WEEK)]
        val mon = months[m - 1]

        val todayKey = dateKey(now)
        val tomCal = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 1) }
        val tomKey = dateKey(tomCal)

        return when (key) {
            todayKey -> "Сегодня · $d $mon, $wd"
            tomKey -> "Завтра · $d $mon, $wd"
            else -> "$d $mon, $wd"
        }
    }

    fun saveScheduleJson(context: Context, jsonStr: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nowStr = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date())
        prefs.edit()
            .putString(KEY_SCHEDULE_JSON, jsonStr)
            .putString(KEY_UPDATED_AT, nowStr)
            .apply()
    }

    fun clearSavedSchedule(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_SCHEDULE_JSON).remove(KEY_UPDATED_AT).apply()
    }

    fun getLastUpdated(context: Context): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_UPDATED_AT, null)
    }

    fun saveCredentials(context: Context, login: String, pass: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_LMS_LOGIN, login.trim())
            .putString(KEY_LMS_PASS, pass)
            .apply()
    }

    fun clearCredentials(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .remove(KEY_LMS_LOGIN)
            .remove(KEY_LMS_PASS)
            .apply()
    }

    fun getSavedLogin(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_LMS_LOGIN, null)

    fun getSavedPassword(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_LMS_PASS, null)

    fun hasCredentials(context: Context): Boolean =
        !getSavedLogin(context).isNullOrBlank() && !getSavedPassword(context).isNullOrEmpty()

    fun loadSchedule(context: Context): Map<String, List<Lesson>> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SCHEDULE_JSON, null) ?: FALLBACK_JSON
        return parseScheduleJson(raw).ifEmpty { parseScheduleJson(FALLBACK_JSON) }
    }

    fun parseScheduleJson(jsonStr: String): Map<String, List<Lesson>> {
        val result = mutableMapOf<String, List<Lesson>>()
        try {
            val obj = JSONObject(jsonStr)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val dayKey = keys.next()
                val arr: JSONArray = obj.optJSONArray(dayKey) ?: continue
                val list = mutableListOf<Lesson>()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    list.add(
                        Lesson(
                            start = item.optString("start", ""),
                            end = item.optString("end", ""),
                            subject = item.optString("subject", ""),
                            type = item.optString("type", ""),
                            room = item.optString("room", "—")
                        )
                    )
                }
                if (list.isNotEmpty()) {
                    result[dayKey] = list
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun resolveDay(schedule: Map<String, List<Lesson>>, now: Calendar): ResolvedDay? {
        val today = dateKey(now)
        val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val sortedKeys = schedule.keys.sorted()

        val todayItems = schedule[today]
        if (!todayItems.isNullOrEmpty()) {
            val lastEnd = toMin(todayItems.last().end)
            if (nowMin < lastEnd) {
                return ResolvedDay(today, todayItems, true)
            }
        }

        for (k in sortedKeys) {
            val items = schedule[k]
            if (k > today && !items.isNullOrEmpty()) {
                return ResolvedDay(k, items, false)
            }
        }
        return null
    }
}
