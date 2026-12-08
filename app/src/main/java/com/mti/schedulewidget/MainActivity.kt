package com.mti.schedulewidget

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var webContainer: LinearLayout
    private lateinit var webView: WebView

    private val lmsExtractJs = """
        (function() {
          const DATE_RE = /(\d{2})\.(\d{2})\.(\d{2,4})/;
          const TIME_RE = /(\d{1,2}:\d{2})\s*[-–—]\s*(\d{1,2}:\d{2})/;
          function pad2(s) { return s.length === 1 ? '0' + s : s; }
          function normTime(t) { const p = t.split(':'); return pad2(p[0]) + ':' + p[1]; }
          function normDate(str) {
            const m = str.match(DATE_RE);
            if (!m) return null;
            const yr = m[3].length === 2 ? '20' + m[3] : m[3];
            return yr + '-' + m[2] + '-' + m[1];
          }
          function clean(s) { return (s || '').replace(/\s+/g, ' ').trim(); }

          const result = {};
          const tables = Array.from(document.querySelectorAll('table'));
          for (const table of tables) {
            const rows = Array.from(table.querySelectorAll('tr'));
            let currentDate = null;
            for (const tr of rows) {
              const cells = Array.from(tr.querySelectorAll('td, th')).map(c => clean(c.innerText));
              if (cells.length < 3) continue;
              for (let i = 0; i < Math.min(2, cells.length); i++) {
                const d = normDate(cells[i]);
                if (d) { currentDate = d; break; }
              }
              let timeIdx = -1;
              let timeMatch = null;
              for (let i = 0; i < cells.length; i++) {
                const tm = cells[i].match(TIME_RE);
                if (tm) { timeIdx = i; timeMatch = tm; break; }
              }
              if (!currentDate || timeIdx === -1) continue;
              const after = cells.slice(timeIdx + 1);
              const subject = after[0] || '';
              if (!subject || /дисциплина/i.test(subject)) continue;

              let type = '';
              let room = '';
              if (after.length >= 4) {
                type = (after[2] || '').toLowerCase();
                room = after[3] || '';
              } else {
                for (let j = 1; j < after.length; j++) {
                  if (/^\d{2,4}[а-яa-z\-]*$/i.test(after[j])) { room = after[j]; break; }
                }
              }
              if (!result[currentDate]) result[currentDate] = [];
              result[currentDate].push({
                start: normTime(timeMatch[1]),
                end: normTime(timeMatch[2]),
                subject: subject,
                type: type,
                room: room || '—'
              });
            }
          }
          return JSON.stringify(result);
        })();
    """.trimIndent()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.status_text)
        webContainer = findViewById(R.id.web_container)
        webView = findViewById(R.id.lms_webview)

        val btnOpenLms = findViewById<Button>(R.id.btn_open_lms)
        val btnExtract = findViewById<Button>(R.id.btn_extract)
        val btnCloseWeb = findViewById<Button>(R.id.btn_close_web)
        val btnRefresh = findViewById<Button>(R.id.btn_refresh_widget)
        val btnReset = findViewById<Button>(R.id.btn_reset_schedule)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.webViewClient = WebViewClient()

        btnOpenLms.setOnClickListener {
            webContainer.visibility = View.VISIBLE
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

        refreshStatus()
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
        statusText.text = "Источник: $source\nДней: ${schedule.size} · Пар: $totalLessons"
    }
}
