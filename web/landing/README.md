# Лендинг

Статичная страница для скачивания APK. Caddy раздаёт её на корне домена (`MONETA_SITE_DOMAIN`) из
`MONETA_WWW_DIR` (на VPS `~/moneta/www`), а рядом по `/updates/` — файлы, которые выкладывает
`scripts/publish-android.sh`. Версию, хэш и размер страница берёт из `updates/android.json`. Без JS кнопка ведёт
на `updates/moneta.apk`.

Выкатка — скопировать папку на VPS:

```bash
rsync -av --delete --exclude README.md web/landing/ <ssh-хост>:moneta/www/
```

Перезапуск Caddy не нужен.
