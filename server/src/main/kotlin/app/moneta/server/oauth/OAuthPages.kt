package app.moneta.server.oauth

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import java.security.SecureRandom
import java.util.Base64

private val random = SecureRandom()

/** Страница входа: без внешних ресурсов, стили и скрипт — только с одноразовым nonce, во фрейм не встраивается. */
internal suspend fun ApplicationCall.respondPage(status: HttpStatusCode, page: (nonce: String) -> String) {
    val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16).also(random::nextBytes))
    noStore()
    // Cross-Origin-Opener-Policy нет нарочно: Claude открывает вход всплывающим окном и ждёт его.
    response.header(
        "Content-Security-Policy",
        "default-src 'none'; style-src 'nonce-$nonce'; script-src 'nonce-$nonce'; img-src data:; connect-src 'self'; " +
            "base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
    )
    response.header("X-Frame-Options", "DENY")
    response.header("Referrer-Policy", "no-referrer")
    response.header("X-Content-Type-Options", "nosniff")
    respondText(page(nonce), ContentType.Text.Html.withCharset(Charsets.UTF_8), status)
}

internal fun escapeHtml(text: String): String = buildString(text.length) {
    text.forEach { c ->
        when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&#39;")
            else -> append(c)
        }
    }
}

internal fun codePage(nonce: String, requestId: String, code: String, redirect: RedirectUri): String {
    val assistant = escapeHtml(redirect.assistant.title)
    val menuItem = if (redirect.assistant == Assistant.CLAUDE) "Подключить Claude" else "Подключить Claude или Gemini"
    val shownCode = code.chunked(code.length / 2).joinToString(" ")
    return page(
        nonce,
        title = "Подключение ${redirect.assistant.title} — moneta",
        body = """
<main id="login" data-id="${escapeHtml(requestId)}" data-code="${escapeHtml(code)}" data-assistant="$assistant">
  <h1>Подключение $assistant</h1>
  <p class="lead">Разрешите доступ кодом с телефона, где установлена moneta.</p>
  <noscript><p class="note">Чтобы вернуться в $assistant после подтверждения, включите в браузере JavaScript и обновите страницу.</p></noscript>
  <p class="note" id="outdated" role="alert" hidden>В вашей moneta пока нельзя подключить $assistant. Обновите приложение и введите этот код ещё раз.</p>
  <div id="active">
    <section class="code" aria-label="Код подключения">
      <p class="digits" id="code">${escapeHtml(shownCode)}</p>
      <button class="btn" id="copy" type="button">Скопировать</button>
    </section>
    <ol>
      <li>Откройте moneta на телефоне.</li>
      <li>Нажмите «Ещё» → «$menuItem».</li>
      <li>Введите код и разрешите доступ.</li>
    </ol>
    <p class="hint">После подтверждения вы вернётесь на <b>${escapeHtml(redirect.host)}</b>.</p>
    <p class="note">Никому не отправляйте этот код: по нему открывается доступ к данным семьи.
      Если вы открыли страницу по чужой ссылке, а не из $assistant, закройте её.</p>
  </div>
  <p class="status" id="status" role="status" aria-live="polite">Ждём подтверждения на телефоне…</p>
  <button class="btn" id="again" type="button" hidden>Получить новый код</button>
</main>
<script nonce="${escapeHtml(nonce)}">$SCRIPT</script>""",
    )
}

internal fun errorPage(nonce: String): String = page(
    nonce,
    title = "Ссылка не подошла — moneta",
    body = """
<main>
  <h1>Ссылка не подошла</h1>
  <p class="lead">Запрос на подключение устарел или пришёл не из Claude и не из Gemini.</p>
  <p class="note">Вернитесь туда и начните подключение moneta заново. Если не поможет, удалите там коннектор и добавьте его ещё раз.</p>
</main>""",
)

private fun page(nonce: String, title: String, body: String): String = """<!doctype html>
<html lang="ru">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${escapeHtml(title)}</title>
<meta name="robots" content="noindex">
<meta name="color-scheme" content="light dark">
<link rel="icon" href="$ICON">
<style nonce="${escapeHtml(nonce)}">$STYLE</style>
</head>
<body>
<header>
  <svg viewBox="0 0 108 108" aria-hidden="true"><rect class="mark" width="108" height="108" rx="24"/><path class="letter" d="M32.88 69.84V48.72a7.92 7.92 0 0 1 15.84 0V69.84M48.72 48.72a7.92 7.92 0 0 1 15.84 0V69.84"/><circle class="dot" cx="73.36" cy="39.92" r="5.28"/></svg>
  <b>moneta<span>.</span></b>
</header>$body
</body>
</html>
"""

private const val ICON =
    "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 108 108'%3E%3Crect width='108' height='108' rx='24' " +
        "fill='%231E6A5A'/%3E%3Cpath d='M32.88 69.84V48.72a7.92 7.92 0 0 1 15.84 0V69.84M48.72 48.72a7.92 7.92 0 0 1 15.84 0V69.84' " +
        "fill='none' stroke='%23F6FAF7' stroke-width='7.04' stroke-linecap='round' stroke-linejoin='round'/%3E" +
        "%3Ccircle cx='73.36' cy='39.92' r='5.28' fill='%23FFB68A'/%3E%3C/svg%3E"

private const val STYLE = """
:root {
  --primary: #1E6A5A; --on-primary: #FFFFFF;
  --primary-container: #A7F2DB; --on-primary-container: #002019;
  --tertiary: #9A4A12;
  --bg: #F6FAF7; --on-bg: #171D1B; --on-variant: #3F4945; --container-high: #E4EAE6;
}
@media (prefers-color-scheme: dark) {
  :root {
    --primary: #86D5C0; --on-primary: #00382E;
    --primary-container: #005143; --on-primary-container: #A7F2DB;
    --tertiary: #FFB68A;
    --bg: #0F1513; --on-bg: #DEE4E0; --on-variant: #BEC9C4; --container-high: #232927;
  }
}
* { box-sizing: border-box; }
[hidden] { display: none !important; }
html { -webkit-text-size-adjust: 100%; }
body {
  margin: 0 auto; padding: 16px 20px 48px; max-width: 520px; background: var(--bg); color: var(--on-bg);
  font: 400 16px/1.5 system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
}
header { display: flex; align-items: center; gap: 10px; font-size: 20px; }
header b { font-weight: 600; }
header span { color: var(--tertiary); }
header svg { width: 32px; height: 32px; }
.mark { fill: #1E6A5A; }
.letter { fill: none; stroke: #F6FAF7; stroke-width: 7.04; stroke-linecap: round; stroke-linejoin: round; }
.dot { fill: #FFB68A; }
h1 { margin: 32px 0 0; font-size: 32px; line-height: 1.2; font-weight: 600; letter-spacing: -0.01em; }
.lead { margin: 8px 0 0; font-size: 17px; color: var(--on-variant); }
.code {
  margin-top: 24px; padding: 24px; border-radius: 24px; text-align: center;
  background: var(--primary-container); color: var(--on-primary-container);
}
.digits {
  margin: 0 0 16px; font: 600 clamp(36px, 12vw, 52px)/1.1 ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  letter-spacing: 0.06em; white-space: nowrap;
}
.btn {
  min-height: 48px; padding: 10px 24px; border: 0; border-radius: 16px; cursor: pointer;
  background: var(--primary); color: var(--on-primary); font: inherit; font-weight: 600;
}
.btn:hover { filter: brightness(1.08); }
.btn:focus-visible { outline: 3px solid var(--tertiary); outline-offset: 3px; }
ol { margin: 24px 0 0; padding-left: 22px; }
li + li { margin-top: 6px; }
.hint { margin: 20px 0 0; color: var(--on-variant); }
.note { margin: 16px 0 0; padding: 12px 14px; border-radius: 12px; background: var(--container-high); }
.status { margin: 24px 0 16px; font-weight: 600; }
@media (prefers-reduced-motion: no-preference) {
  .waiting { animation: pulse 2s ease-in-out infinite; }
  @keyframes pulse { 50% { opacity: .55; } }
}
"""

/** Адрес возврата приходит с сервера уже проверенным; данные страницы — только в `data-*`, не внутри скрипта. */
private const val SCRIPT = """
(function () {
  "use strict";
  var login = document.getElementById("login");
  var active = document.getElementById("active");
  var status = document.getElementById("status");
  var copy = document.getElementById("copy");
  var again = document.getElementById("again");
  var outdated = document.getElementById("outdated");
  var done = false, busy = false, timer = 0;

  function show(text, waiting) {
    if (status.textContent !== text) status.textContent = text;
    status.classList.toggle("waiting", waiting);
  }
  function finish(text, expired) {
    done = true;
    clearTimeout(timer);
    active.hidden = true;
    outdated.hidden = true;
    again.hidden = !expired;
    show(text, false);
  }
  function poll() {
    if (done || busy) return;
    busy = true;
    clearTimeout(timer);
    var abort = new AbortController();
    var limit = setTimeout(function () { abort.abort(); }, 15000);
    fetch("/oauth/authorize/status", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ id: login.dataset.id }),
      cache: "no-store",
      credentials: "omit",
      signal: abort.signal
    }).then(function (response) {
      if (response.status === 404) return finish("Код устарел.", true);
      if (!response.ok) throw new Error("status");
      return response.json().then(function (answer) {
        if (answer.status === "approved") {
          finish("Готово, возвращаемся в " + login.dataset.assistant + "…", false);
          location.replace(answer.redirect);
        } else {
          outdated.hidden = !answer.outdatedApp;
          show("Ждём подтверждения на телефоне…", true);
        }
      });
    }).catch(function () {
      if (!done) show("Нет связи с сервером. Пробуем ещё раз…", false);
    }).then(function () {
      clearTimeout(limit);
      busy = false;
      if (!done) timer = setTimeout(poll, 2000);
    });
  }

  copy.addEventListener("click", function () {
    function copied() {
      copy.textContent = "Скопировано";
      setTimeout(function () { copy.textContent = "Скопировать"; }, 2000);
    }
    function select() { getSelection().selectAllChildren(document.getElementById("code")); }
    if (navigator.clipboard) navigator.clipboard.writeText(login.dataset.code).then(copied, select);
    else select();
  });
  again.addEventListener("click", function () { location.reload(); });
  document.addEventListener("visibilitychange", function () { if (!document.hidden) poll(); });
  status.classList.add("waiting");
  timer = setTimeout(poll, 2000);
})();
"""
