// ============================================================================
// Расписание МТИ • Scriptable 4×2 (Medium) + надёжный автосинк с lms.mti.moscow
// ============================================================================

const SCRIPT_VERSION = "1.6";

const CONFIG = {
  lmsUrl: "https://lms.mti.moscow/schedule/academ",
  scriptUpdateUrl: "https://raw.githubusercontent.com/blsdxvmip/ggslvl/main/ios/ScheduleWidget.js",
  bgFileName: "schedule_bg_4x2.jpg",
  cacheFileName: "schedule_lms_cache.json",
  keychainLogin: "mti_lms_login",
  keychainPass: "mti_lms_pass",
  // Затемнение фона (0.0 – 0.8)
  bgDim: 0.38,
  // Считать кэш устаревшим, если не обновлялся дольше N часов
  staleHours: 24,
  // Для проверки вида в конкретное время (например "2026-12-08T17:30:00"), иначе null
  testDate: null,
};

const SHORT_NAMES = {
  "Проектирование web-сайтов": "Web-сайты",
  "Администрирование информационных систем": "Администрирование ИС",
  "Безопасность операционных систем и баз данных": "Безопасность ОС и БД",
  "Нейронные сети": "Нейронные сети",
  "Информационная безопасность и защита информации": "Инф. безопасность",
};

// Без зашитого устаревшего расписания — виджет показывает ТОЛЬКО реальные данные с lms.mti.moscow
const FALLBACK_SCHEDULE = {};

// --- ЦВЕТА ---
const C = {
  bg: new Color("#000000"),
  white: new Color("#FFFFFF"),
  white85: new Color("#FFFFFF", 0.85),
  white55: new Color("#FFFFFF", 0.55),
  white32: new Color("#FFFFFF", 0.32),
  divider: new Color("#FFFFFF", 0.12),
  pillBg: new Color("#FFFFFF", 0.12),
  liveGreen: new Color("#32D74B"),
  warnAmber: new Color("#FF9F0A"),
  barTrack: new Color("#FFFFFF", 0.18),
};

// ============================================================================
// ХРАНИЛИЩЕ И КЭШ (локально на устройстве, без конфликтов iCloud)
// ============================================================================

function getLocalFM() {
  return FileManager.local();
}

function getBgFM() {
  try {
    return FileManager.iCloud();
  } catch (e) {
    return FileManager.local();
  }
}

function getPath(fm, name) {
  return fm.joinPath(fm.documentsDirectory(), name);
}

async function loadScheduleWithMeta() {
  const fm = getLocalFM();
  const path = getPath(fm, CONFIG.cacheFileName);
  if (fm.fileExists(path)) {
    try {
      const parsed = JSON.parse(fm.readString(path));
      if (parsed && parsed.schedule && Object.keys(parsed.schedule).length > 0) {
        return {
          schedule: parsed.schedule,
          source: "lms",
          updatedAt: parsed.updatedAt || null,
        };
      }
    } catch (e) {}
  }
  return {
    schedule: FALLBACK_SCHEDULE,
    source: "fallback",
    updatedAt: null,
  };
}

function saveSchedule(schedule) {
  const fm = getLocalFM();
  const path = getPath(fm, CONFIG.cacheFileName);
  const payload = {
    updatedAt: new Date().toISOString(),
    schedule,
  };
  fm.writeString(path, JSON.stringify(payload, null, 2));
}

async function loadBackground() {
  const fm = getBgFM();
  const path = getPath(fm, CONFIG.bgFileName);
  if (!fm.fileExists(path)) return null;

  try {
    if (fm.isFileStoredIniCloud(path) && !fm.isFileDownloaded(path)) {
      await fm.downloadFileFromiCloud(path);
    }
    const img = fm.readImage(path);
    if (!img) return null;

    const W = 720;
    const H = 338;
    const ctx = new DrawContext();
    ctx.size = new Size(W, H);
    ctx.opaque = true;
    ctx.respectScreenScale = false;

    const scale = Math.max(W / img.size.width, H / img.size.height);
    const dw = img.size.width * scale;
    const dh = img.size.height * scale;
    ctx.drawImageInRect(img, new Rect((W - dw) / 2, (H - dh) / 2, dw, dh));

    ctx.setFillColor(new Color("#000000", CONFIG.bgDim));
    ctx.fillRect(new Rect(0, 0, W, H));

    return ctx.getImage();
  } catch (e) {
    return null;
  }
}

// ============================================================================
// СИНХРОНИЗАЦИЯ С LMS.MTI.MOSCOW (ТОЧНЫЙ ПАРСЕР С ROWSPAN/COLSPAN И ЗАГОЛОВКАМИ)
// ============================================================================

const LMS_EXTRACT_JS = `
(function() {
  const DATE_RE = /(\\d{2})\\.(\\d{2})\\.(\\d{2,4})/;
  const TIME_RE = /(\\d{1,2}:\\d{2})\\s*[-–—]\\s*(\\d{1,2}:\\d{2})/;

  function pad2(s) { return s.length === 1 ? '0' + s : s; }
  function normTime(t) {
    const p = t.split(':');
    return pad2(p[0]) + ':' + p[1];
  }
  function normDate(str) {
    const m = (str || '').match(DATE_RE);
    if (!m) return null;
    const yr = m[3].length === 2 ? '20' + m[3] : m[3];
    return yr + '-' + m[2] + '-' + m[1];
  }
  function clean(s) {
    return (s || '').replace(/\\s+/g, ' ').trim();
  }

  // Строим точную 2D-сетку таблицы с учётом rowspan и colspan,
  // чтобы объединённые ячейки никогда не сдвигали номер аудитории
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

  function parseTables() {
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

        // 1. Дата (проверяем ДО проверки длины строки — строка даты может быть в 1 ячейке)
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

        // 2. Время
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

        // 3. Дисциплина
        const subject = colMap.subject !== -1
          ? (row[colMap.subject] || '')
          : (row[timeIdx + 1] || '');
        if (!subject || /^(курс|дисциплина|предмет)$/i.test(subject)) continue;

        // 4. Вид занятия
        let type = '';
        if (colMap.type !== -1) {
          type = (row[colMap.type] || '').toLowerCase();
        } else if (row.length > timeIdx + 3) {
          type = (row[timeIdx + 3] || '').toLowerCase();
        }
        if (/экз/i.test(type)) type = 'экз';

        // 5. Аудитория — колонка «Место проведения» («206в В» -> «206в»), исключая ФИО
        const ROOM_RE = /^\\d{2,4}\\s*[а-яa-z]?(\\s+[а-яa-z])?$/i;
        const ONLINE_RE = /^(онлайн|дист|дот|сдо|zoom|teams|вебинар|спортзал)/i;
        const TEACHER_RE = /^[А-ЯЁ][а-яё\\-]+\\s+[А-ЯЁ]\\.\\s*[А-ЯЁ]?\\.?$/;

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
        room = room.replace(/^(\\d{2,4}[а-яa-z])\\s+[а-яa-z]$/i, '$1');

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
          room: roomClean,
        });
      }
    }

    // Сортируем пары внутри каждого дня по времени начала
    for (const k of Object.keys(result)) {
      result[k].sort((a, b) => a.start.localeCompare(b.start));
    }
    return result;
  }

  try {
    const data = parseTables();
    const total = Object.values(data).reduce((s, a) => s + a.length, 0);
    const hasLoginForm = !!document.querySelector('input[type="password"]');
    return { ok: total > 0, total: total, hasLoginForm: hasLoginForm, data: data, url: location.href };
  } catch (e) {
    return { ok: false, error: String(e), url: location.href };
  }
})();
`;

function hasSavedCredentials() {
  return Keychain.contains(CONFIG.keychainLogin) && Keychain.contains(CONFIG.keychainPass);
}

async function promptCredentials() {
  const a = new Alert();
  a.title = "Вход в lms.mti.moscow";
  a.message = "Данные сохранятся зашифрованно в связке ключей iOS (Keychain).";
  const currentLogin = Keychain.contains(CONFIG.keychainLogin) ? Keychain.get(CONFIG.keychainLogin) : "";
  a.addTextField("Логин", currentLogin);
  a.addSecureTextField("Пароль", "");
  a.addAction("Сохранить");
  if (hasSavedCredentials()) {
    a.addDestructiveAction("Удалить сохранённый вход");
  }
  a.addCancelAction("Отмена");

  const idx = await a.presentAlert();
  if (idx === 0) {
    const login = (a.textFieldValue(0) || "").trim();
    const pass = a.textFieldValue(1) || "";
    if (login && pass) {
      Keychain.set(CONFIG.keychainLogin, login);
      Keychain.set(CONFIG.keychainPass, pass);
      return true;
    }
  } else if (hasSavedCredentials() && idx === 1) {
    Keychain.remove(CONFIG.keychainLogin);
    Keychain.remove(CONFIG.keychainPass);
  }
  return false;
}

function makeAutoLoginJS(login, password) {
  return `
(function() {
  const LOGIN = ${JSON.stringify(login)};
  const PASS = ${JSON.stringify(password)};

  function setNativeValue(el, val) {
    const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
    setter.call(el, val);
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }

  try {
    const passEl =
      document.getElementById('popupPassword') ||
      Array.from(document.querySelectorAll('input[type="password"]')).find(
        el => el.style.display !== 'none' && el.offsetParent !== null && !el.disabled
      ) ||
      document.querySelector('input[type="password"]');
    if (!passEl) return { submitted: false, reason: 'no_form' };

    const form = document.getElementById('popupLogin') || passEl.closest('form') || document;
    const loginCandidates = Array.from(
      form.querySelectorAll('input[type="text"], input[type="email"], input:not([type])')
    ).filter(el => el !== passEl && el.style.display !== 'none' && el.offsetParent !== null && !el.disabled);

    const loginEl =
      document.getElementById('popupUsername') ||
      form.querySelector('input[name*="login" i], input[name*="user" i], input[name*="email" i]') ||
      loginCandidates[0];

    if (!loginEl) return { submitted: false, reason: 'no_login_input' };

    setNativeValue(loginEl, LOGIN);
    setNativeValue(passEl, PASS);

    const submitBtn =
      document.getElementById('popupLoginBtn') ||
      form.querySelector('button[type="submit"], input[type="submit"]') ||
      Array.from(form.querySelectorAll('button, a')).find(b => /войти|вход|login|sign in/i.test(b.innerText || ''));

    if (window.$ && $('#popupLogin').length) {
      $('#popupLogin').submit();
    } else if (submitBtn) {
      submitBtn.click();
    } else if (passEl.form) {
      passEl.form.submit();
    } else {
      return { submitted: false, reason: 'no_submit' };
    }

    return { submitted: true };
  } catch (e) {
    return { submitted: false, error: String(e) };
  }
})();
`;
}

function sleep(ms) {
  return new Promise((resolve) => Timer.schedule(ms, false, resolve));
}

function withTimeout(promise, ms) {
  return Promise.race([
    promise,
    sleep(ms).then(() => null),
  ]);
}

async function pollExtract(wv, maxAttempts = 10) {
  let last = null;
  for (let i = 0; i < maxAttempts; i++) {
    try {
      const res = await withTimeout(wv.evaluateJavaScript(LMS_EXTRACT_JS, false), 4000);
      if (res) {
        last = res;
        if (res.ok) return res;
        if (res.hasLoginForm) return res;
      }
    } catch (e) {}
    await sleep(400);
  }
  return last;
}

async function syncFromLMS(silentOnly = false) {
  const wv = new WebView();
  await withTimeout(wv.loadURL(CONFIG.lmsUrl), 15000);

  // 1. Пробуем сразу забрать расписание (синхронный JS без зависаний)
  let res = await pollExtract(wv, 8);

  // 2. Если разлогинило и сохранены данные в Keychain — пробуем войти автоматически
  if ((!res || !res.ok) && hasSavedCredentials()) {
    const login = Keychain.get(CONFIG.keychainLogin);
    const pass = Keychain.get(CONFIG.keychainPass);
    const loginRes = await withTimeout(
      wv.evaluateJavaScript(makeAutoLoginJS(login, pass), false),
      4000
    );

    if (loginRes && loginRes.submitted) {
      await sleep(2500);
      await withTimeout(wv.loadURL(CONFIG.lmsUrl), 15000);
      res = await pollExtract(wv, 10);
    }
  }

  // 3. Фоллбэк: если всё ещё не получилось (и запуск ручной) — открываем браузер
  if ((!res || !res.ok) && !silentOnly) {
    await wv.present(true);
    res = await pollExtract(wv, 4);
  }

  if (res && res.ok && res.data && Object.keys(res.data).length > 0) {
    saveSchedule(res.data);
    const days = Object.keys(res.data).length;
    const total = Object.values(res.data).reduce((sum, arr) => sum + arr.length, 0);
    return { ok: true, days, total, data: res.data };
  }
  return { ok: false };
}

// ============================================================================
// УТИЛИТЫ ВРЕМЕНИ И РЕНДЕРА
// ============================================================================

function getNow() {
  return CONFIG.testDate ? new Date(CONFIG.testDate) : new Date();
}

function dateKey(d) {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

function toMin(hhmm) {
  const [h, m] = hhmm.split(":").map(Number);
  return h * 60 + m;
}

function shortName(s) {
  return SHORT_NAMES[s] || s;
}

function formatLeft(mins) {
  if (mins < 60) return `${mins}м`;
  const h = Math.floor(mins / 60);
  const m = mins % 60;
  return m ? `${h}ч ${m}м` : `${h}ч`;
}

function formatDayLabel(key, now) {
  const [y, m, d] = key.split("-").map(Number);
  const dt = new Date(y, m - 1, d);
  const wd = ["вс", "пн", "вт", "ср", "чт", "пт", "сб"][dt.getDay()];
  const mon = ["янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек"][m - 1];

  const today = dateKey(now);
  const tom = dateKey(new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1));

  if (key === today) return `Сегодня · ${d} ${mon}, ${wd}`;
  if (key === tom) return `Завтра · ${d} ${mon}, ${wd}`;
  return `${d} ${mon}, ${wd}`;
}

function isCacheStale(meta, now) {
  if (meta.source !== "lms" || !meta.updatedAt) return true;
  const ageMs = now.getTime() - new Date(meta.updatedAt).getTime();
  return ageMs > CONFIG.staleHours * 3600 * 1000;
}

function formatUpdatedShort(isoStr) {
  if (!isoStr) return "нет";
  const d = new Date(isoStr);
  const dd = String(d.getDate()).padStart(2, "0");
  const mm = String(d.getMonth() + 1).padStart(2, "0");
  const hh = String(d.getHours()).padStart(2, "0");
  const mi = String(d.getMinutes()).padStart(2, "0");
  return `${dd}.${mm} ${hh}:${mi}`;
}

function resolveDay(schedule, now) {
  const today = dateKey(now);
  const nowMin = now.getHours() * 60 + now.getMinutes();
  const keys = Object.keys(schedule).sort();

  if (schedule[today] && schedule[today].length) {
    const lastEnd = toMin(schedule[today][schedule[today].length - 1].end);
    if (nowMin < lastEnd) {
      return { key: today, items: schedule[today], isToday: true };
    }
  }

  for (const k of keys) {
    if (k > today && schedule[k] && schedule[k].length) {
      return { key: k, items: schedule[k], isToday: false };
    }
  }
  return null;
}

function drawProgressLine(progress, width, height) {
  const p = Math.max(0.02, Math.min(1, progress));
  const ctx = new DrawContext();
  ctx.size = new Size(width, height);
  ctx.opaque = false;
  ctx.respectScreenScale = true;

  const r = height / 2;
  const track = new Path();
  track.addRoundedRect(new Rect(0, 0, width, height), r, r);
  ctx.addPath(track);
  ctx.setFillColor(C.barTrack);
  ctx.fillPath();

  const fill = new Path();
  fill.addRoundedRect(new Rect(0, 0, Math.max(height, width * p), height), r, r);
  ctx.addPath(fill);
  ctx.setFillColor(C.white);
  ctx.fillPath();

  return ctx.getImage();
}

function nextRefresh(now, day) {
  if (!day || !day.isToday) return new Date(now.getTime() + 30 * 60 * 1000);
  const nowMin = now.getHours() * 60 + now.getMinutes();
  for (const c of day.items) {
    const s = toMin(c.start);
    const e = toMin(c.end);
    if (nowMin >= s && nowMin < e) return new Date(now.getTime() + 5 * 60 * 1000);
    if (nowMin < s) return new Date(now.getTime() + Math.min(s - nowMin, 15) * 60 * 1000);
  }
  return new Date(now.getTime() + 15 * 60 * 1000);
}

// ============================================================================
// ВИДЖЕТ 4×2 (MEDIUM)
// ============================================================================

async function createWidget() {
  const w = new ListWidget();
  const now = getNow();
  const nowMin = now.getHours() * 60 + now.getMinutes();
  const meta = await loadScheduleWithMeta();
  const schedule = meta.schedule;
  const day = resolveDay(schedule, now);
  const stale = isCacheStale(meta, now);

  w.refreshAfterDate = nextRefresh(now, day);

  const bg = await loadBackground();
  if (bg) {
    w.backgroundImage = bg;
  } else {
    w.backgroundColor = C.bg;
  }

  w.setPadding(15, 18, 14, 18);

  if (!day) {
    w.addSpacer();
    const t = w.addText("Пар больше нет");
    t.font = Font.semiboldSystemFont(16);
    t.textColor = C.white;
    const s = w.addText("Обнови расписание из LMS");
    s.font = Font.regularSystemFont(12);
    s.textColor = C.white55;
    w.addSpacer();
    return w;
  }

  let heroIdx = 0;
  let isLive = false;
  let progress = 0;
  let rightStatus = "";

  if (day.isToday) {
    let found = false;
    for (let i = 0; i < day.items.length; i++) {
      const s = toMin(day.items[i].start);
      const e = toMin(day.items[i].end);
      if (nowMin >= s && nowMin < e) {
        heroIdx = i;
        isLive = true;
        progress = (nowMin - s) / (e - s);
        rightStatus = `−${formatLeft(e - nowMin)}`;
        found = true;
        break;
      }
      if (nowMin < s) {
        heroIdx = i;
        rightStatus = `через ${formatLeft(s - nowMin)}`;
        found = true;
        break;
      }
    }
    if (!found) heroIdx = day.items.length - 1;
  } else {
    heroIdx = 0;
    rightStatus = `${day.items[0].start} – ${day.items[day.items.length - 1].end}`;
  }

  const hero = day.items[heroIdx];
  const upcoming = day.items.slice(heroIdx + 1);

  // 1. Верхняя строка
  const top = w.addStack();
  top.layoutHorizontally();
  top.centerAlignContent();

  if (isLive) {
    const dot = top.addStack();
    dot.size = new Size(6, 6);
    dot.cornerRadius = 3;
    dot.backgroundColor = C.liveGreen;
    top.addSpacer(6);

    const liveTxt = top.addText("Сейчас");
    liveTxt.font = Font.semiboldSystemFont(11);
    liveTxt.textColor = C.liveGreen;

    top.addSpacer(6);
    const sep = top.addText("·");
    sep.font = Font.regularSystemFont(11);
    sep.textColor = C.white32;
    top.addSpacer(6);
  }

  const dayTxt = top.addText(formatDayLabel(day.key, now));
  dayTxt.font = Font.mediumSystemFont(11);
  dayTxt.textColor = C.white55;

  // Показываем метку, если данные устарели или используются встроенные (FALLBACK),
  // чтобы никогда не перепутать кэш с живым LMS
  if (meta.source === "fallback") {
    top.addSpacer(6);
    const warn = top.addText("• оффлайн");
    warn.font = Font.mediumSystemFont(10);
    warn.textColor = C.warnAmber;
  } else if (stale) {
    top.addSpacer(6);
    const warn = top.addText("• обнови");
    warn.font = Font.mediumSystemFont(10);
    warn.textColor = C.warnAmber;
  }

  top.addSpacer();

  const statusTxt = top.addText(rightStatus);
  statusTxt.font = Font.mediumMonospacedSystemFont(11);
  statusTxt.textColor = isLive ? C.white85 : C.white55;

  w.addSpacer(8);

  // 2. Главная пара
  const heroRow = w.addStack();
  heroRow.layoutHorizontally();
  heroRow.centerAlignContent();

  const heroTitle = heroRow.addText(shortName(hero.subject));
  heroTitle.font = Font.semiboldSystemFont(17);
  heroTitle.textColor = C.white;
  heroTitle.lineLimit = 1;
  heroTitle.minimumScaleFactor = 0.78;

  heroRow.addSpacer();
  heroRow.addSpacer(10);

  const roomPill = heroRow.addStack();
  roomPill.backgroundColor = C.pillBg;
  roomPill.cornerRadius = 8;
  roomPill.setPadding(3, 8, 3, 8);
  const roomTxt = roomPill.addText(hero.room);
  roomTxt.font = Font.semiboldMonospacedSystemFont(12);
  roomTxt.textColor = C.white;

  w.addSpacer(3);

  const sub = w.addStack();
  sub.layoutHorizontally();
  sub.centerAlignContent();

  const heroTime = sub.addText(`${hero.start} – ${hero.end}`);
  heroTime.font = Font.regularMonospacedSystemFont(11);
  heroTime.textColor = C.white55;

  if (hero.type === "экз") {
    sub.addSpacer(8);
    const ex = sub.addText("Экзамен");
    ex.font = Font.mediumSystemFont(11);
    ex.textColor = C.white85;
  }

  if (isLive) {
    w.addSpacer(7);
    const barImg = drawProgressLine(progress, 295, 2.5);
    const bar = w.addImage(barImg);
    bar.imageSize = new Size(295, 2.5);
  }

  // 3. Остальные пары дня
  if (upcoming.length > 0) {
    w.addSpacer();

    const line = w.addStack();
    line.size = new Size(295, 0.5);
    line.backgroundColor = C.divider;

    w.addSpacer(7);

    const maxRows = isLive ? 2 : 3;
    const shown = upcoming.slice(0, maxRows);

    for (let i = 0; i < shown.length; i++) {
      const item = shown[i];
      const r = w.addStack();
      r.layoutHorizontally();
      r.centerAlignContent();

      const tm = r.addText(item.start);
      tm.font = Font.regularMonospacedSystemFont(11);
      tm.textColor = C.white55;

      r.addSpacer(10);

      const subj = r.addText(shortName(item.subject));
      subj.font = Font.regularSystemFont(12);
      subj.textColor = C.white85;
      subj.lineLimit = 1;
      subj.minimumScaleFactor = 0.85;

      r.addSpacer();
      r.addSpacer(8);

      const rm = r.addText(item.room);
      rm.font = Font.mediumMonospacedSystemFont(11);
      rm.textColor = C.white55;

      if (i < shown.length - 1) w.addSpacer(4);
    }
  } else {
    w.addSpacer();
  }

  return w;
}

function summarizeDayForAlert(schedule) {
  const now = getNow();
  const day = resolveDay(schedule, now);
  if (!day) return "Ближайших пар не найдено.";
  const lines = day.items.map((x) => `• ${x.start}–${x.end}  ${shortName(x.subject)}  [${x.room}]`);
  return `Ближайший день (${day.key}):\n` + lines.join("\n");
}

async function updateScriptFromGitHub(onlyIfNewer = false) {
  try {
    const req = new Request(`${CONFIG.scriptUpdateUrl}?t=${Date.now()}`);
    req.timeoutInterval = onlyIfNewer ? 5 : 15;
    const code = await req.loadString();
    if (!code || code.length < 500 || !code.includes("SCRIPT_VERSION")) {
      return { ok: false, updated: false, reason: "Получен некорректный файл с GitHub." };
    }
    const m = code.match(/const SCRIPT_VERSION\s*=\s*"([^"]+)"/);
    const remoteVer = m ? m[1] : "?";
    if (onlyIfNewer && remoteVer === SCRIPT_VERSION) {
      return { ok: true, updated: false, remoteVer };
    }
    const scriptPath = module.filename;
    let fm = FileManager.local();
    try {
      const icloud = FileManager.iCloud();
      if (icloud.fileExists(scriptPath)) fm = icloud;
    } catch (e) {}
    fm.writeString(scriptPath, code);
    return { ok: true, updated: true, remoteVer };
  } catch (e) {
    return { ok: false, updated: false, reason: String(e) };
  }
}

// ============================================================================
// ТОЧКА ВХОДА
// ============================================================================

if (config.runsInWidget) {
  const widget = await createWidget();
  Script.setWidget(widget);
} else if (args.shortcutParameter === "sync") {
  // Тихая автосинхронизация из приложения «Команды» (Shortcuts) + автообновление кода
  await updateScriptFromGitHub(true);
  await syncFromLMS(true);
} else {
  const bgFm = getBgFM();
  const bgPath = getPath(bgFm, CONFIG.bgFileName);
  const hasBg = bgFm.fileExists(bgPath);
  const hasCreds = hasSavedCredentials();
  const meta = await loadScheduleWithMeta();

  const a = new Alert();
  a.title = `Расписание 4×2 · v${SCRIPT_VERSION}`;
  a.message =
    meta.source === "lms"
      ? `Источник: LMS (${formatUpdatedShort(meta.updatedAt)})`
      : "Нет данных с LMS — нажми «Обновить с lms.mti.moscow»";
  a.addAction("Обновить с lms.mti.moscow");
  a.addAction("Проверить загруженные пары");
  a.addAction(hasCreds ? "Изменить логин/пароль LMS" : "Настроить автовход в LMS");
  a.addAction("Предпросмотр");
  a.addAction(hasBg ? "Сменить фото фона" : "Выбрать фото фона");
  a.addAction("Обновить скрипт с GitHub");
  if (hasBg) a.addDestructiveAction("Убрать фото");
  a.addCancelAction("Отмена");

  const res = await a.presentSheet();

  if (res === 0) {
    const autoUpd = await updateScriptFromGitHub(true);
    const sync = await syncFromLMS(false);
    const updNote = autoUpd && autoUpd.updated ? `\n\nСкрипт также обновлён до v${autoUpd.remoteVer}.` : "";
    const info = new Alert();
    info.title = sync.ok ? "Расписание обновлено" : "Не удалось загрузить";
    info.message = sync.ok
      ? `Загружено дней: ${sync.days}, пар: ${sync.total}.\n\n${summarizeDayForAlert(sync.data)}${updNote}`
      : `Проверь логин/пароль или войди в открывшемся окне, дождись таблицы и нажми «Готово».${updNote}`;
    info.addAction("ОК");
    await info.presentAlert();
    if (sync.ok) {
      await (await createWidget()).presentMedium();
    }
  } else if (res === 1) {
    const info = new Alert();
    info.title = meta.source === "lms" ? `LMS (${formatUpdatedShort(meta.updatedAt)})` : "Нет данных";
    info.message = summarizeDayForAlert(meta.schedule);
    info.addAction("ОК");
    await info.presentAlert();
  } else if (res === 2) {
    const saved = await promptCredentials();
    if (saved) {
      const sync = await syncFromLMS(false);
      const info = new Alert();
      info.title = sync.ok ? "Автовход работает" : "Данные сохранены";
      info.message = sync.ok
        ? `Загружено дней: ${sync.days}, пар: ${sync.total}.\n\n${summarizeDayForAlert(sync.data)}`
        : "Попробуй нажать «Обновить с lms.mti.moscow».";
      info.addAction("ОК");
      await info.presentAlert();
    }
  } else if (res === 3) {
    await (await createWidget()).presentMedium();
  } else if (res === 4) {
    try {
      const img = await Photos.fromLibrary();
      if (img) {
        bgFm.writeImage(bgPath, img);
        await (await createWidget()).presentMedium();
      }
    } catch (e) {}
  } else if (res === 5) {
    const upd = await updateScriptFromGitHub();
    const info = new Alert();
    info.title = upd.ok ? `Скрипт обновлён (v${upd.remoteVer})` : "Ошибка обновления";
    info.message = upd.ok
      ? "Код скрипта успешно перезаписан с GitHub. Запусти скрипт ещё раз, чтобы применилась новая версия."
      : `Не удалось скачать обновление: ${upd.reason}`;
    info.addAction("ОК");
    await info.presentAlert();
  } else if (hasBg && res === 6) {
    bgFm.remove(bgPath);
    await (await createWidget()).presentMedium();
  }
}

Script.complete();
