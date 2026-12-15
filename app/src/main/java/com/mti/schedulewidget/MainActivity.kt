package com.mti.schedulewidget

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var menuContainer: ScrollView
    private lateinit var webContainer: LinearLayout
    private lateinit var webView: WebView
    private lateinit var btnCredentials: Button
    private lateinit var btnUpdate: Button

    private var autoSyncActive = false
    private var autoLoginTried = false
    private var redirectedAfterLogin = false

    private val releaseApkUrl =
        "https://github.com/blsdxvmip/ggslvl/releases/download/latest/app-debug.apk"
    private val gradleCheckUrl =
        "https://raw.githubusercontent.com/blsdxvmip/ggslvl/main/app/build.gradle.kts"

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

    private fun makeAutoLoginJs(login: String, password: String): String {
        val loginJson = JSONObject.quote(login)
        val passJson = JSONObject.quote(password)
        return """
            (function() {
              const LOGIN = $loginJson;
              const PASS = $passJson;
              const passEl =
                document.getElementById('popupPassword') ||
                Array.from(document.querySelectorAll('input[type="password"]')).find(
                  el => el.style.display !== 'none' && el.offsetParent !== null && !el.disabled
                );
              if (!passEl) return 'no_form';

              const form = document.getElementById('popupLogin') || passEl.closest('form') || document;
              const loginEl =
                document.getElementById('popupUsername') ||
                form.querySelector('input[name*="login" i], input[name*="user" i], input[name*="email" i]') ||
                Array.from(form.querySelectorAll('input[type="text"], input[type="email"]')).find(
                  el => el.style.display !== 'none' && el.offsetParent !== null && !el.disabled
                );
              if (!loginEl) return 'no_login';

              loginEl.value = LOGIN;
              loginEl.dispatchEvent(new Event('input', { bubbles: true }));
              loginEl.dispatchEvent(new Event('change', { bubbles: true }));

              passEl.value = PASS;
              passEl.dispatchEvent(new Event('input', { bubbles: true }));
              passEl.dispatchEvent(new Event('change', { bubbles: true }));

              const submitBtn = document.getElementById('popupLoginBtn') ||
                form.querySelector('button[type="submit"], input[type="submit"]');
              if (window.${'$'} && ${'$'}('#popupLogin').length) {
                ${'$'}('#popupLogin').submit();
              } else if (submitBtn) {
                submitBtn.click();
              } else if (passEl.form) {
                passEl.form.submit();
              } else {
                return 'no_submit';
              }
              return 'submitted';
            })();
        """.trimIndent()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.status_text)
        menuContainer = findViewById(R.id.menu_container)
        webContainer = findViewById(R.id.web_container)
        webView = findViewById(R.id.lms_webview)

        val btnOpenLms = findViewById<Button>(R.id.btn_open_lms)
        btnCredentials = findViewById(R.id.btn_credentials)
        val btnExtract = findViewById<Button>(R.id.btn_extract)
        val btnCloseWeb = findViewById<Button>(R.id.btn_close_web)
        val btnRefresh = findViewById<Button>(R.id.btn_refresh_widget)
        val btnReset = findViewById<Button>(R.id.btn_reset_schedule)
        btnUpdate = findViewById(R.id.btn_check_update)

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
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!autoSyncActive) return
                tryAutoExtractOrLogin(url ?: "")
            }
        }

        btnOpenLms.setOnClickListener {
            startLmsSync()
        }

        btnCredentials.setOnClickListener {
            showCredentialsDialog()
        }

        btnExtract.setOnClickListener {
            extractScheduleFromWebView(showErrorToast = true)
        }

        btnCloseWeb.setOnClickListener {
            autoSyncActive = false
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
        checkLatestVersionAsync()
    }

    private fun startLmsSync() {
        autoSyncActive = true
        autoLoginTried = false
        redirectedAfterLogin = false
        menuContainer.visibility = View.GONE
        webContainer.visibility = View.VISIBLE
        webView.requestFocus()
        webView.loadUrl(ScheduleData.LMS_URL)
    }

    private fun tryAutoExtractOrLogin(currentUrl: String) {
        webView.evaluateJavascript(lmsExtractJs) { raw ->
            val unescaped = decodeJsString(raw)
            val parsed = ScheduleData.parseScheduleJson(unescaped)
            if (parsed.isNotEmpty()) {
                autoSyncActive = false
                ScheduleData.saveScheduleJson(this, unescaped)
                ScheduleWidgetProvider.updateAllWidgets(this)
                val totalLessons = parsed.values.sumOf { it.size }
                Toast.makeText(
                    this,
                    "Обновлено автоматически: дней ${parsed.size}, пар $totalLessons",
                    Toast.LENGTH_LONG
                ).show()
                webContainer.visibility = View.GONE
                menuContainer.visibility = View.VISIBLE
                refreshStatus()
                return@evaluateJavascript
            }

            if (ScheduleData.hasCredentials(this)) {
                if (!autoLoginTried) {
                    val login = ScheduleData.getSavedLogin(this) ?: return@evaluateJavascript
                    val pass = ScheduleData.getSavedPassword(this) ?: return@evaluateJavascript
                    webView.evaluateJavascript(makeAutoLoginJs(login, pass)) { loginRaw ->
                        val res = decodeJsString(loginRaw)
                        if (res == "submitted") {
                            autoLoginTried = true
                        }
                    }
                } else if (!redirectedAfterLogin && !currentUrl.contains("/schedule/academ")) {
                    redirectedAfterLogin = true
                    webView.loadUrl(ScheduleData.LMS_URL)
                }
            }
        }
    }

    private fun extractScheduleFromWebView(showErrorToast: Boolean) {
        webView.evaluateJavascript(lmsExtractJs) { raw ->
            val unescaped = decodeJsString(raw)
            val parsed = ScheduleData.parseScheduleJson(unescaped)
            if (parsed.isNotEmpty()) {
                autoSyncActive = false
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
            } else if (showErrorToast) {
                Toast.makeText(
                    this,
                    "Таблица не найдена. Войди в LMS и дождись загрузки расписания.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun showCredentialsDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val loginInput = EditText(this).apply {
            hint = "Логин / Email от LMS"
            setText(ScheduleData.getSavedLogin(this@MainActivity) ?: "")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        val passInput = EditText(this).apply {
            hint = "Пароль"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        container.addView(loginInput)
        container.addView(passInput)

        val builder = AlertDialog.Builder(this)
            .setTitle("Автовход в lms.mti.moscow")
            .setView(container)
            .setPositiveButton("Сохранить и обновить") { _, _ ->
                val l = loginInput.text.toString().trim()
                val p = passInput.text.toString()
                if (l.isNotEmpty() && p.isNotEmpty()) {
                    ScheduleData.saveCredentials(this, l, p)
                    refreshStatus()
                    startLmsSync()
                } else {
                    Toast.makeText(this, "Введи логин и пароль", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Отмена", null)

        if (ScheduleData.hasCredentials(this)) {
            builder.setNeutralButton("Удалить вход") { _, _ ->
                ScheduleData.clearCredentials(this)
                refreshStatus()
                Toast.makeText(this, "Сохранённый вход удалён", Toast.LENGTH_SHORT).show()
            }
        }
        builder.show()
    }

    private fun checkLatestVersionAsync() {
        Thread {
            try {
                val conn = URL("$gradleCheckUrl?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                if (conn.responseCode == 200) {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    val codeMatch = Regex("""versionCode\s*=\s*(\d+)""").find(text)
                    val nameMatch = Regex("""versionName\s*=\s*"([^"]+)"""").find(text)
                    val remoteCode = codeMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    val remoteName = nameMatch?.groupValues?.get(1) ?: ""
                    @Suppress("DEPRECATION")
                    val localCode = packageManager.getPackageInfo(packageName, 0).versionCode
                    if (remoteCode > localCode && remoteName.isNotEmpty()) {
                        runOnUiThread {
                            btnUpdate.text = "Доступно обновление v$remoteName — скачать"
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (webContainer.visibility == View.VISIBLE) {
            if (webView.canGoBack()) {
                webView.goBack()
            } else {
                autoSyncActive = false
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
            "1.5"
        }
        btnCredentials.text = if (ScheduleData.hasCredentials(this)) {
            "Изменить логин/пароль LMS (${ScheduleData.getSavedLogin(this)})"
        } else {
            "Настроить автовход в LMS"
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
