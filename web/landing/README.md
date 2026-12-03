# Лендинг

Статичная страница для скачивания APK. Caddy раздаёт её на корне домена (`MONETA_SITE_DOMAIN`) из
`MONETA_WWW_DIR` (на VPS `~/moneta/www`), а рядом по `/updates/` — файлы, которые выкладывает
`scripts/publish-android.sh`. Версию, хэш и размер страница берёт из `updates/android.json`. Без JS кнопка ведёт
на `updates/moneta.apk`.

`join.html` (Caddy отдаёт его по `/join`) — страница приглашения: ссылка `https://<домен>/join?c=<код>` из «Поделиться»
открывает приложение через App Links, а без приложения — эту страницу с кнопкой скачивания и кодом.
`.well-known/assetlinks.json` — привязка домена к приложению `app.moneta` по отпечатку release-сертификата (публичный).

Выкатка — скопировать папку на VPS:

```bash
rsync -av --delete --exclude README.md web/landing/ <ssh-хост>:moneta/www/
```

Перезапуск Caddy не нужен.
