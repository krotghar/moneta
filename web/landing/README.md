# Лендинг

Статичная страница о проекте: возможности, как пользоваться (без сервера или свой сервер), установка APK;
веб-версия (`app/`) — ссылкой в подвале. Скриншоты в `img/` — снимки desktop-превью фич на синтетике
(`:feature:*:run --args="snapshot …"`), webp по теме. Иконки — SVG-пути Material Symbols Rounded из шрифта
`core:designsystem`, спрайтом в странице. Caddy раздаёт её на корне домена (`MONETA_SITE_DOMAIN`) из
`MONETA_WWW_DIR` (на VPS `~/moneta/www`), а рядом по `/updates/` — файлы, которые выкладывает
`scripts/publish-android.sh`. Версию, хэш и размер страница берёт из `updates/android.json`. Без JS кнопка ведёт
на `updates/moneta.apk`.

`weblogin.html` (`/weblogin`) — куда ведёт QR входа в веб-версию, когда приложение его не открыло: код из `#c=` и как войти. На iPhone и iPad — кнопка «Открыть в приложении» (`moneta://weblogin?c=`).

`join.html` (Caddy отдаёт его по `/join`) — страница приглашения: ссылка `https://<домен>/join?c=<код>` из «Поделиться»
открывает приложение через App Links, а без приложения — эту страницу с кнопкой скачивания и кодом.
`.well-known/assetlinks.json` — привязка домена к приложению `app.moneta` по отпечатку release-сертификата (публичный).

Выкатка — скопировать папку на VPS:

```bash
rsync -av --delete --exclude README.md web/landing/ <ssh-хост>:moneta/www/
```

Перезапуск Caddy не нужен.
