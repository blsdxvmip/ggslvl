package com.mti.schedulewidget

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.util.Calendar

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var menuContainer: ScrollView
    private lateinit var webContainer: LinearLayout
    private lateinit var webView: WebView

    private val releaseApkUrl =
        "https://github.com/blsdxvmip/ggslvl/releases/download/latest/app-debug.apk"

    // Точный 2D-парсер с учётом rowspan/colspan и заголовков колонок
    private val lmsExtractJs = """
        (function() {
          const DATE_RE = /(\d{2})\.(\d{2})\.(\d{2,4})/;
          const TIME_RE = /(\d{1,2}:\d{2})\s*[-–—]\s*(\d{1,2}:\d{2})/;
          function pad2(s) { return s.length === 1 ? '0' + s : s; }
          function normTime(t) { const p = t.split(':'); return pad2(p[0]) + ':' + p[1]; }
          function normDate(str) {
            const m = (str || '').match(DATE_RE);
            if (!m) return null;
            const yr = m[3].length === 2 ? '20' + m[3] : m[3];
            return yr + '-' + m[2] + '-' + m[1];
          }
          function clean(s) { return (s || '').replace(/\s+/g, ' ').trim(); }

          function buildGrid(table) {
            const rows = Array.from(table.querySelectorAll('tr')).filter(tr => tr.closest('table') === table);
            const grid = [];
            for (let r = 0; r < rows.length; r++) {
              if (!grid[r]) grid[r] = [];
              const cells = Array.from(rows[r].children).filter(el => el.tagName === 'TD' || el.tagName === 'TH');
              let col = 0;
              for (const cell of cells) {
                while (grid[r][col] !== undefined) col++;
                const rs = Math.max(1, parseInt(cell.getAttribute('rowspan') || '1', 10) || 1);
                const cs = Math.max(1, parseInt(cell.getAttribute('colspan') || '1', 10) || 1);
                const text = clean(cell.innerText || cell.textContent);
                for (let dr = 0; dr < rs; dr++) {
                  if (!grid[r + dr]) grid[r + dr] = [];
                  for (let dc = 0; dc < cs; dc++) {
                    grid[r + dr][col + dc] = text;
                  }
                }
                col += cs;
              }
            }
            return grid;
          }

          function detectColumns(grid) {
            const map = { date: -1, time: -1, subject: -1, type: -1, room: -1 };
            for (let r = 0; r < Math.min(grid.length, 5); r++) {
              const lower = (grid[r] || []).map(c => (c || '').toLowerCase());
              const subjIdx = lower.findIndex(c => /курс|дисциплин|предмет/.test(c));
              const roomIdx = lower.findIndex(c => /место|ауд|каб|помещ/.test(c));
              if (subjIdx !== -1 || roomIdx !== -1) {
                map.date = lower.findIndex(c => /дата/.test(c));
                map.time = lower.findIndex(c => /время/.test(c));
                map.subject = subjIdx;
                map.type = lower.findIndex(c => /вид|тип/.test(c));
                map.room = roomIdx;
                break;
              }
            }
            return map;
          }

          function isVisible(el) {
            try {
              const st = window.getComputedStyle(el);
              return st.display !== 'none' && st.visibility !== 'hidden';
            } catch (e) {
              return true;
            }
          }

          const result = {};
          const seen = new Set();
          const allTables = Array.from(document.querySelectorAll('table'));
          const visibleTables = allTables.filter(isVisible);
          const tables = visibleTables.length > 0 ? visibleTables : allTables;

          for (const table of tables) {
            const grid = buildGrid(table);
            if (grid.length === 0) continue;
            const colMap = detectColumns(grid);
            let currentDate = null;

            for (const row of grid) {
              if (!row || row.length === 0) continue;

              if (colMap.date !== -1 && row[colMap.date]) {
                const d = normDate(row[colMap.date]);
                if (d) currentDate = d;
              } else {
                for (let i = 0; i < row.length; i++) {
                  const d = normDate(row[i]);
                  if (d) { currentDate = d; break; }
                }
              }

              if (row.length < 3) continue;

              let timeIdx = -1;
              let timeMatch = null;
              if (colMap.time !== -1 && row[colMap.time]) {
                const tm = row[colMap.time].match(TIME_RE);
                if (tm) { timeIdx = colMap.time; timeMatch = tm; }
              }
              if (timeIdx === -1) {
                for (let i = 0; i < row.length; i++) {
                  const tm = (row[i] || '').match(TIME_RE);
                  if (tm) { timeIdx = i; timeMatch = tm; break; }
                }
              }
              if (!currentDate || timeIdx === -1) continue;

              const subject = colMap.subject !== -1
                ? (row[colMap.subject] || '')
                : (row[timeIdx + 1] || '');
              if (!subject || /^(курс|дисциплина|предмет)$/i.test(subject)) continue;

              let type = '';
              if (colMap.type !== -1) {
                type = (row[colMap.type] || '').toLowerCase();
              } else if (row.length > timeIdx + 3) {
                type = (row[timeIdx + 3] || '').toLowerCase();
              }
              if (/экз/i.test(type)) type = 'экз';

              const ROOM_RE = /^\d{2,4}\s*[а-яa-z]?(\s+[а-яa-z])?$/i;
              const ONLINE_RE = /^(онлайн|дист|дот|сдо|zoom|teams|вебинар|спортзал)/i;
              const TEACHER_RE = /^[А-ЯЁ][а-яё\-]+\s+[А-ЯЁ]\.\s*[А-ЯЁ]?\.?$/;

              let room = '';
              if (colMap.room !== -1 && row[colMap.room] && !TEACHER_RE.test(row[colMap.room])) {
                room = row[colMap.room];
              }
              if (!room || (!ROOM_RE.test(room) && !ONLINE_RE.test(room))) {
                for (let j = timeIdx + 1; j < row.length; j++) {
                  const val = row[j] || '';
                  if (ROOM_RE.test(val) || ONLINE_RE.test(val)) {
                    room = val;
                    break;
                  }
                }
              }
              room = room.replace(/^(\d{2,4}[а-яa-z])\s+[а-яa-z]$/i, '$' + '1');

              const start = normTime(timeMatch[1]);
              const end = normTime(timeMatch[2]);
              const roomClean = room || '—';
              const dedupKey = currentDate + '|' + start + '|' + end + '|' + subject + '|' + roomClean;
              if (seen.has(dedupKey)) continue;
              seen.add(dedupKey);

              if (!result[currentDate]) result[currentDate] = [];
              result[currentDate].push({
                start: start,
                end: end,
                subject: subject,
                type: type,
                room: roomClean
              });
            }
          }

          for (const k of Object.keys(result)) {
            result[k].sort((a, b) => a.start.localeCompare(b.start));
          }
          return JSON.stringify(result);
        })();
    """.trimIndent()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.status_text)
        menuContainer = findViewById(R.id.menu_container)
        webContainer = findViewById(R.id.web_container)
        webView = findViewById(R.id.lms_webview)

        val btnOpenLms = findViewById<Button>(R.id.btn_open_lms)
        val btnExtract = findViewById<Button>(R.id.btn_extract)
        val btnCloseWeb = findViewById<Button>(R.id.btn_close_web)
        val btnRefresh = findViewById<Button>(R.id.btn_refresh_widget)
        val btnReset = findViewById<Button>(R.id.btn_reset_schedule)
        val btnUpdate = findViewById<Button>(R.id.btn_check_update)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = WebChromeClient()

        btnOpenLms.setOnClickListener {
            menuContainer.visibility = View.GONE
            webContainer.visibility = View.VISIBLE
            webView.requestFocus()
            webView.loadUrl(ScheduleData.LMS_URL)
        }

        btnExtract.setOnClickListener {
            webView.evaluateJavascript(lmsExtractJs) { raw ->
                val unescaped = decodeJsString(raw)
                val parsed = ScheduleData.parseScheduleJson(unescaped)
                if (parsed.isNotEmpty()) {
                    ScheduleData.saveScheduleJson(this, unescaped)
                    ScheduleWidgetProvider.updateAllWidgets(this)
                    val totalLessons = parsed.values.sumOf { it.size }
                    Toast.makeText(
                        this,
                        "Загружено дней: ${parsed.size}, пар: $totalLessons",
                        Toast.LENGTH_LONG
                    ).show()
                    webContainer.visibility = View.GONE
                    menuContainer.visibility = View.VISIBLE
                    refreshStatus()
                } else {
                    Toast.makeText(
                        this,
                        "Таблица не найдена. Войди в LMS и дождись загрузки расписания.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        btnCloseWeb.setOnClickListener {
            webContainer.visibility = View.GONE
            menuContainer.visibility = View.VISIBLE
        }

        btnRefresh.setOnClickListener {
            ScheduleWidgetProvider.updateAllWidgets(this)
            Toast.makeText(this, "Виджет обновлён", Toast.LENGTH_SHORT).show()
            refreshStatus()
        }

        btnReset.setOnClickListener {
            ScheduleData.clearSavedSchedule(this)
            ScheduleWidgetProvider.updateAllWidgets(this)
            Toast.makeText(this, "Сброшено на встроенное расписание", Toast.LENGTH_SHORT).show()
            refreshStatus()
        }

        btnUpdate.setOnClickListener {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(releaseApkUrl))
            startActivity(intent)
        }

        refreshStatus()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (webContainer.visibility == View.VISIBLE) {
            if (webView.canGoBack()) {
                webView.goBack()
            } else {
                webContainer.visibility = View.GONE
                menuContainer.visibility = View.VISIBLE
            }
            return
        }
        super.onBackPressed()
    }

    private fun decodeJsString(raw: String?): String {
        if (raw.isNullOrEmpty() || raw == "null") return "{}"
        return try {
            JSONObject("{\"v\":$raw}").getString("v")
        } catch (_: Exception) {
            "{}"
        }
    }

    private fun refreshStatus() {
        val schedule = ScheduleData.loadSchedule(this)
        val totalLessons = schedule.values.sumOf { it.size }
        val updated = ScheduleData.getLastUpdated(this)
        val source = if (updated != null) "LMS ($updated)" else "Встроенное расписание"
        val ver = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            "1.1"
        }
        val day = ScheduleData.resolveDay(schedule, Calendar.getInstance())
        val preview = if (day != null) {
            "\nБлижайшее (${day.key}): " + day.items.joinToString(", ") {
                "${it.start} [${it.room}]"
            }
        } else {
            ""
        }
        statusText.text = "Версия: v$ver · Источник: $source\nДней: ${schedule.size} · Пар: $totalLessons$preview"
    }
}
