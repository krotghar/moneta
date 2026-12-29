# Сервер синхронизации moneta

Ktor + Postgres. Хранит семью (участники, устройства), слитое состояние записей и курсы валют (ЦБА, рыночные,
банки), раз в несколько часов докачивает курсы. Протокол — модуль `sync:protocol`; клиент синхронизации пока не
написан, сервер проверяется тестами и сценарием «два устройства».
На сервере с несколькими семьями по `/v1/rates` видно, какие валюты и примерно с какого года нужны кому-то из них.

Эндпоинты: `/v1/health`, `/v1/families`, `/v1/join`, `/v1/family`, `/v1/invites`, `/v1/devices/{id}`,
`/v1/sync/push`, `/v1/sync/pull`, `/v1/rates`, `/v1/families/{familyId}/owner-invites`, `/v1/web/login…` (вход в
веб-версию, см. ниже), `/oauth/…` и `/.well-known/oauth-…` (вход из Claude и Gemini, см. ниже). Токен устройства —
заголовок `Authorization: Bearer <token>`; в базе хранится только SHA-256 токена и кода приглашения.

## Локальный запуск (Docker)

Нужны Docker с compose plugin и JDK 17+. Образ содержит только рантайм, поэтому дистрибутив собирается на хосте
(сборка внутри Docker не работает: конфигурация Gradle поднимает Android-модули).

```bash
./gradlew :server:installDist
server/deploy/fetch-web.sh                  # веб той же версии из GitHub Release, без сборки; версии без
                                            # релиза — --from, см. «В комплекте с сервером»
cp server/deploy/.env.example server/deploy/.env
# заполнить server/deploy/.env: POSTGRES_PASSWORD и MONETA_BOOTSTRAP_SECRET (openssl rand -base64 32)
docker compose -f server/deploy/compose.yaml up --build -d
curl http://127.0.0.1:8080/v1/health        # напрямую, порт слушает только localhost
curl -k https://localhost/v1/health         # через Caddy, внутренний сертификат
```

Веб-версия открывается на `https://localhost/app/` (см. «Веб-версия `/app`»).

Сценарий двух устройств против живого сервера (секрет — из `.env`, в git и в историю команд лучше не попадать):

```bash
./gradlew :server:smokeTest -Dmoneta.smoke.url=http://127.0.0.1:8080 -Dmoneta.smoke.bootstrapSecret=<секрет>
```

Остановить и стереть данные: `docker compose -f server/deploy/compose.yaml down -v`.

## Запуск без Docker (разработка)

```bash
export MONETA_DB_URL=jdbc:postgresql://localhost:5432/moneta
export MONETA_DB_USER=moneta
export MONETA_DB_PASSWORD=<пароль>
export MONETA_BOOTSTRAP_SECRET=<секрет>
./gradlew :server:run
```

Переменные: `MONETA_DB_URL`, `MONETA_DB_USER`, `MONETA_DB_PASSWORD` (обязательные), `MONETA_BOOTSTRAP_SECRET`
(пусто — создание семьи и восстановление владельца выключены, 404), `MONETA_PORT` (8080), `MONETA_RATES_ENABLED`
(true), `MONETA_INVITE_TTL_HOURS` (24), `MONETA_CONNECTOR_URL` (пусто — выключены коннектор и вход из Claude и Gemini, см. «Коннектор для Claude и Gemini»),
`MONETA_AUTH_RATE_LIMIT_PER_MINUTE` (10 запросов в минуту на IP, у IPv6 —
на сеть /64, для `/v1/families`, `/v1/join`, owner-invites, входа в веб-версию). Миграции Flyway применяются на старте.

Пределы ожидания Postgres (`DbLimits`): соединение из пула и блокировка — 10 с, запрос — 30 с, молчание базы — 45 с. Когда
предел истёк, клиент получает 503 и повторит запрос; в логе — `Database unavailable`, для вызовов помощника — `Backend call failed`.
На миграции при старте пределы не действуют.

## Деплой на VPS

1. Сервер: 1 vCPU / 1 ГБ RAM (с коннектором для Claude и Gemini — 2 ГБ), Ubuntu LTS, Docker Engine с compose plugin. Откройте только 22, 80 и 443
   (`ufw allow 22,80,443/tcp`, `ufw enable`); порт 8080 слушает только `127.0.0.1`, Postgres наружу не публикуется.
2. DNS: A-запись домена (`<домен>`) на адрес VPS. Caddy сам получит сертификат Let's Encrypt, HTTP перенаправляется
   на HTTPS.
3. На своей машине соберите дистрибутив и скопируйте файлы:
   ```bash
   ./gradlew :server:installDist
   server/deploy/fetch-web.sh
   ssh <пользователь>@<домен> 'mkdir -p moneta/deploy moneta/build/install/server moneta/build/install/web'
   rsync -a server/deploy/ <пользователь>@<домен>:moneta/deploy/
   rsync -a server/build/install/server/ <пользователь>@<домен>:moneta/build/install/server/
   rsync -a --delete server/build/install/web/ <пользователь>@<домен>:moneta/build/install/web/
   ```
   Образ собирается из `moneta/build/install/server`, поэтому на VPS каталоги должны лежать рядом: `moneta/deploy`
   и `moneta/build/install/server`; веб-версию Caddy берёт из `moneta/build/install/web`. `rsync` создаёт только
   последний каталог пути, поэтому первый раз их создаёт `mkdir -p`.
4. На VPS: `cd moneta/deploy && cp .env.example .env`, заполните `MONETA_DOMAIN=<домен>`, `POSTGRES_PASSWORD`,
   `MONETA_BOOTSTRAP_SECRET` (`openssl rand -base64 32`), права `chmod 600 .env`. `.env` не копируйте обратно и не
   коммитьте.
5. Запуск: `docker compose up -d --build`; проверка: `curl https://<домен>/v1/health`, веб-версия —
   `https://<домен>/app/`.

### Создание семьи

Семью создаёт приложение (4.2) запросом с секретом из `.env`. Для проверки руками:

```bash
curl -X POST https://<домен>/v1/families \
  -H 'X-Bootstrap-Secret: <secret>' -H 'Content-Type: application/json' \
  -d '{"familyName":"Семья","memberName":"Имя","deviceName":"Телефон"}'
```

В ответе — `token` устройства владельца; он показывается один раз. Дальше владелец выдаёт коды приглашений
(`POST /v1/invites`, код `XXXX-XXXX`, живёт 24 часа, одноразовый), по коду участник вступает через `/v1/join`.
Каждое устройство — отдельный участник. После создания семьи секрет можно убрать: очистите
`MONETA_BOOTSTRAP_SECRET` в `.env` и выполните `docker compose up -d` (создание семьи и восстановление владельца
тогда отвечают 404; чтобы восстановить владельца, секрет придётся вернуть).

### Потеряли телефон владельца

Владелец — тот, у кого есть доступ к VPS и секрет из `.env`. Секрет хранится только в `.env` на VPS (не в git, не в
логах). Верните `MONETA_BOOTSTRAP_SECRET` в `.env`, перезапустите сервер и запросите код восстановления:

```bash
curl -X POST https://<домен>/v1/families/<familyId>/owner-invites -H 'X-Bootstrap-Secret: <secret>'
```

`familyId` есть в ответе `GET /v1/family` с любого устройства семьи или в таблице `family` базы. В ответе — код
вида `XXXX-XXXX`; на новом устройстве вступите по нему: оно станет новым устройством существующего владельца. Потерянное
устройство отзовите с нового: `DELETE /v1/devices/<id>` (последнее активное устройство владельца в приложении отозвать
нельзя; вкладки веб-версии при этом не считаются).

### Обновление

Соберите новый дистрибутив (`./gradlew :server:installDist`) и возьмите веб той же версии
(`server/deploy/fetch-web.sh`), скопируйте всё на VPS (первый раз с вебом — сначала
`mkdir -p moneta/build/install/web` на VPS):

```bash
rsync -a --exclude .env server/deploy/ <пользователь>@<домен>:moneta/deploy/
rsync -a server/build/install/server/ <пользователь>@<домен>:moneta/build/install/server/
rsync -a --delete server/build/install/web/ <пользователь>@<домен>:moneta/build/install/web/
```

`--exclude .env`: после локального запуска в `server/deploy/.env` лежит локальный `.env`, он не должен затереть
серверный. На VPS — `docker compose up -d --build --force-recreate caddy server`: `--force-recreate` нужен Caddy,
чтобы он увидел новый `Caddyfile` и новые тома из `compose.yaml`. Миграции применятся сами; дальше новый веб Caddy
отдаёт без перезапуска.

### Бэкап

Ежедневно по cron, хранить вне VPS:

```bash
docker compose -f moneta/deploy/compose.yaml exec -T postgres pg_dump -U moneta moneta | gzip > moneta-$(date +%F).sql.gz
```

Восстановление: пустая база, `gunzip -c moneta-<дата>.sql.gz | docker compose exec -T postgres psql -U moneta moneta`.
В бэкапе нет открытых токенов (только хеши); `.env` храните отдельно.

## Обновления приложения (Android)

Приложение подписывается release-ключом и обновляется само: Caddy раздаёт статичный `android.json` и APK из каталога
`/srv/updates`, который на VPS — `~/moneta/updates` (вне `deploy/`, чтобы `rsync server/deploy/` его не трогал).

### Папка приватных настроек сборки

Подпись и вшитый адрес сервера лежат в папке вне git, по умолчанию `~/.moneta-private/signing`. Другую папку задают
`moneta.signing.dir` в `local.properties` или переменная окружения `MONETA_SIGNING_DIR`.

1. Ключ (один раз; **не терять** — без него обновление поверх установленного невозможно):
   ```bash
   keytool -genkeypair -v -keystore moneta-release.jks -alias moneta -keyalg RSA -keysize 4096 -validity 10000
   ```
   Файл `.jks` положите в папку подписи.
2. `keystore.properties` рядом с ним:
   ```properties
   storeFile=moneta-release.jks
   storePassword=<пароль>
   keyAlias=moneta
   keyPassword=<пароль>
   ```
   Нет файла — `assembleRelease` соберёт неподписанный `androidApp-release-unsigned.apk`.
3. `server.properties` (необязателен):
   ```properties
   updateServerUrl=https://sync.<корень>
   ```
   Адрес сервера обновлений вшивается в сборку: с него берётся `updates/android.json` (всегда, и в семье на своём
   сервере), на него же уходит «Сообщить о проблеме» вне семьи. Сервером синка он **не** служит: адрес сервера
   семьи вводится при создании семьи и приходит в приглашении. Старый ключ `syncServerUrl` читается как запасной,
   если `updateServerUrl` нет (так собирает CI). Нет файла — самообновления в сборке нет. В release нужен `https://`,
   в debug допустим и `http://`. Адрес должен быть вида `https://sync.<корень>`: из него собираются App Links и
   https-приглашения (см. «Приглашение ссылкой https»).

### Раздача на VPS

Первый раз: `mkdir -p ~/moneta/updates ~/moneta/www`, скопируйте новые `Caddyfile` и `compose.yaml` (`rsync -a server/deploy/ …`) и
выполните `docker compose up -d`. Каталог обновлений задаёт `MONETA_UPDATES_DIR` в `.env` (по умолчанию `../updates`
относительно `deploy/`). Второй сайт Caddy (`MONETA_SITE_DOMAIN`, статика из `MONETA_WWW_DIR`) раздаёт те же файлы
по `/updates/`.

### Публикация

Создайте `~/.moneta-private/publish.env` (в git не попадает):

```bash
MONETA_PUBLISH_SSH=<пользователь>@<домен>
MONETA_PUBLISH_DIR=moneta/updates
MONETA_PUBLISH_URL=https://<домен>
```

Затем в файле `changes.txt` — по строке на пункт списка изменений — и:

```bash
scripts/publish-android.sh changes.txt            # собрать, залить, проверить
scripts/publish-android.sh --dry-run changes.txt  # только собрать в build/publish/
```

Скрипт собирает подписанный APK и сверяет сертификат с отпечатком в `web/landing/.well-known/assetlinks.json`.
Потом кладёт на VPS `moneta-<версия>.apk` и стабильную копию `moneta.apk`, затем через rsync атомарно подменяет
`android.json` и сверяет его с локальным. Версия берётся из `androidApp/build.gradle.kts` (`versionCode` должен
расти). Переменные `MONETA_PUBLISH_*` можно задать и окружением, без файла. На VPS скрипт работает только через rsync
(в том числе под `rrsync`), каталог `MONETA_PUBLISH_DIR` должен существовать.

### Релиз через GitHub Actions

Ветки: задачи спринта сливаются в ветку `sprintNN` (от main), в конце спринта в ней поднимают `versionName`/`versionCode`
и кладут `release-notes/<versionName>.txt`; **мерж `sprintNN` в main запускает релиз** — `.github/workflows/release.yml`
на push в main. Если тег `v<versionName>` уже есть (версию не подняли — например, правка CI прямо в main), релиз
пропускается с предупреждением. Вручную: Actions → Release → Run workflow (флаг `dry_run` по умолчанию включён: сборка
и проверка подписи без публикации; без `dry_run` создаёт тег `v<versionName>` на выбранном коммите). Проверка CI —
`.github/workflows/ci.yml` на push в main, `sprint*` и `web-v1` и на PR.

Список изменений — файл `release-notes/<versionName>.txt` (по строке на пункт, пустые строки пропускаются, как в
`changes.txt`), без него релиз падает. Тег `v<versionName>` и GitHub Release создаёт сам релиз.

Релиз собирает и подписывает APK, публикует его
`scripts/publish-android.sh` и выкатывает `web/landing/` с веб-версией в `app/` → `~/moneta/www`
(`scripts/publish-site.sh`, см. «Веб-версия `/app`») и `web/issue/` (+ шрифты лендинга) → `~/moneta/issue`.
В конце прикрепляет к GitHub Release APK и архив веб-версии
`moneta-web-<versionName>.tar.gz` (дерево `app/` с `.br`/`.gz` — его берёт `server/deploy/fetch-web.sh`). Сервер синка CI не деплоит.

Секреты лежат в environment `release` репозитория: `SIGNING_KEYSTORE_BASE64`, `SIGNING_KEYSTORE_PROPERTIES`
(`storeFile` — имя файла без пути), `SERVER_PROPERTIES`, `DEPLOY_SSH_KEY`, `DEPLOY_KNOWN_HOSTS`, `DEPLOY_HOST`.
Адрес публикации CI берётся из `syncServerUrl` в `SERVER_PROPERTIES` (ключ `updateServerUrl` CI не читает —
в секрете оставьте `syncServerUrl`). Его хост и корень домена маскируются в логах. На VPS CI заходит
пользователем `moneta-ci`: его ключ ограничен `rrsync -wo ~deploy/moneta`, а писать он может только в `updates`,
`www` и `issue`.

### Формат `android.json`

```json
{"versionCode": 12, "versionName": "0.2.1", "apk": "moneta-0.2.1.apk",
 "sha256": "<64 hex>", "size": 12345678, "date": "2026-12-03", "changes": ["Строка изменения"]}
```

`apk` — путь относительно каталога манифеста или абсолютный `http(s)://`. Приложение проверяет манифест раз в сутки при
старте и по кнопке, сверяет SHA-256 скачанного файла и открывает системный установщик.

## Форма баг-репорта

Страница `web/issue/` на отдельном поддомене: семья отправляет отчёты, сервер хранит их в Postgres (`bug_report`,
скриншоты — `bug_report_screenshot`), с данными семей они не связаны.

- `POST /v1/reports` — JSON `{what, steps, appVersion, screenshots: [base64]}`, личный код в заголовке `X-Report-Code`.
  Коды — `MONETA_REPORT_CODES=Имя=код,Имя=код` (код от 8 символов); кто сообщил, сервер берёт по коду. До 3 скриншотов
  JPEG/PNG/WebP по 1,5 МБ. С верным кодом отправки не ограничены; попыток с неверным кодом с одного IP — не больше
  `MONETA_REPORT_FAILED_ATTEMPTS_PER_HOUR` (10) в час. Ответ `201 {"id": N}` — номер отчёта.
- Из приложения: устройство семьи берёт `POST /v1/reports/link` (Bearer-токен устройства) одноразовую ссылку на 30 минут
  и открывает форму `https://issue.<домен>/#t=<ссылка>&v=<версия>`. Страница спрашивает `GET /v1/reports/link/whoami`
  (заголовок `X-Report-Token`) и отправляет отчёт с тем же заголовком; кто сообщил — «участник (устройство)». Ссылка
  гаснет после первого принятого отчёта или перезапуска сервера (хранится в памяти).
- Вход на сайт через приложение (для компьютера): страница делает `POST /v1/reports/login` — `{id, code}`, человек вводит
  6-символьный код в приложении («Ещё» → «Войти на сайт», `POST /v1/reports/login/approve` под токеном устройства),
  страница опросом `GET /v1/reports/login/{id}` получает вход браузера (`X-Report-Session`, подпись ключом из
  `MONETA_BOOTSTRAP_SECRET`, 90 дней, продлевается через whoami; запросы на вход — в памяти, 10 минут). Отзыв устройства
  гасит и его вход на сайте; смена секрета бутстрапа гасит все входы. Подтверждения ссылкой нет нарочно — иначе вход,
  начатый кем угодно, подтверждался бы одним нажатием.
- Видео: тот же `POST /v1/reports` с `Content-Type: multipart/form-data` — поле `report` (JSON той же схемы, файловая часть `application/json`, не больше 8 МиБ, больше — 413) и поле
  `video` (файл, одно). До 50 МБ, размер считается по факту потока, а не по заголовку; тип `video/*` и сигнатура
  (mp4/mov/webm/3gp). Тело принимается потоком, ссылка из приложения гасится только после принятого видео. Файлы лежат
  на томе `report_files` (`MONETA_REPORT_FILES_DIR`, в compose `/var/lib/moneta/reports`), в базе — метаданные
  (`bug_report_video`); в `pg_dump`-бэкап видео не попадают, и это нарочно. Старые клиенты (JSON без видео) работают как
  раньше.
- `GET /v1/reports?since=N` (по 100 штук), `GET /v1/reports/{id}/screenshots/{n}`, `GET /v1/reports/{id}/videos/{n}`,
  `DELETE /v1/reports/{id}` (удаляет и файл видео) — под `X-Bootstrap-Secret`.
- `MONETA_REPORT_CODES` пуст — отправить можно только по ссылке из приложения. Новый член семьи без приложения —
  дописать код и `docker compose up -d server`.

На сайте `MONETA_ISSUE_DOMAIN` Caddy пропускает к серверу только `POST /v1/reports`, `POST /v1/reports/login`,
`GET /v1/reports/link/whoami` и `GET /v1/reports/login/*`;
читать отчёты — через основной домен. Приложение выводит адрес формы из адреса сервера: `sync.<домен>` →
`issue.<домен>`.

Веб-версия на сайте лендинга (`https://<корень>/app`) знает только адрес своей страницы и выводит форму из него:
`<корень>` → `issue.<корень>`. Лендинг она узнаёт по файлу `/.well-known/assetlinks.json` с `app.moneta`: без этого файла на
сайте строки «Сообщить о проблеме» в ней не будет. На своём сервере с другим доменом (не `sync.…`) строки тоже нет.

### Включение на VPS

1. DNS: A-запись поддомена на адрес VPS (в Cloudflare — DNS only, иначе Let's Encrypt не выдаст сертификат по HTTP).
2. В `.env`: `MONETA_ISSUE_DOMAIN=<поддомен>`, `MONETA_REPORT_CODES=<Имя>=<код>,…` (код, например,
   `openssl rand -hex 5`).
3. `mkdir -p ~/moneta/issue`, обновить `Caddyfile` и `compose.yaml`, пересобрать сервер (`./gradlew :server:installDist`,
   `rsync`), `docker compose up -d --build`.
4. Залить страницу — `web/issue/README.md`.

Обновление с поддержкой видео: сервер выкатывать до формы. После обновления `Caddyfile`, `compose.yaml` и `Dockerfile` —
`docker compose up -d --build` (том `report_files` создастся сам); Caddyfile применяется перезапуском caddy
(`docker compose restart caddy`), не `caddy reload`: файл смонтирован отдельно, и работающий контейнер после подмены
файла (rsync, многие редакторы) видит старый.

### Как забирать отчёты

`~/.moneta-private/reports.env` (вне git):

```bash
MONETA_REPORTS_URL=https://<домен сервера>
MONETA_BOOTSTRAP_SECRET=<секрет из .env>
```

```bash
scripts/fetch-reports.sh               # новые отчёты → ~/.moneta-private/reports/<N>/, краткий список
scripts/fetch-reports.sh --delete 12   # удалить отчёт на сервере и локально
```

Номер последнего забранного отчёта хранится в `~/.moneta-private/reports/.last-id`. Если базу на сервере пересоздали
(`down -v`), номера начнутся заново — удалите `.last-id`, иначе скрипт будет считать, что новых отчётов нет.

## Приглашение ссылкой https (App Links)

«Поделиться» в приглашении шлёт `https://<корень>/join?c=<код>`: мессенджеры делают её ссылкой, а Android открывает
приложение (App Links). Работает, только если:

- адрес обновлений в сборке (`updateServerUrl`, иначе `syncServerUrl` в `server.properties`) — `https://sync.<корень>`:
  из него собирается intent-filter с `autoVerify`; другой вид (например `updates.<корень>`) — App Links нет, и
  «Поделиться» шлёт `moneta://join?server=…&code=…`. Лендинг (`MONETA_SITE_DOMAIN`) — на самом `<корень>`;
- https-ссылку получает только семья на этом же `sync.<корень>`; семьи на своём сервере — `moneta://join` с `server`;
- `web/landing/.well-known/assetlinks.json` содержит SHA-256 release-сертификата, которым подписан APK
  (`apksigner verify --print-certs moneta.apk`). Сменили ключ — обновите отпечаток.

Без приложения или до проверки домена ссылка открывает `join.html` на лендинге: кнопка скачивания и код крупно.
Проверка на устройстве: `adb shell pm get-app-links app.moneta` — домен в состоянии `verified`.

## Веб-версия `/app`

Веб-версия — статика (Compose под wasm) по пути `/app`: на основном домене сервера (`MONETA_DOMAIN`) — в комплекте
с сервером, и на сайте лендинга (`MONETA_SITE_DOMAIN`), если он есть. Данные она берёт тем же синком: запросы
относительные (`/v1/...`), и Caddy проксирует `/v1/*` на сервер. Один origin — поэтому CORS и куки не нужны, а адрес
сервера в сборку не вшивается.

### В комплекте с сервером

Свой сервер раздаёт веб-версию на `https://<домен>/app/` — отдельный домен и сборка не нужны. Готовый веб лежит
архивом `moneta-web-<версия>.tar.gz` в GitHub Release; `server/deploy/fetch-web.sh` скачивает архив той же версии,
что в чекауте (`versionName` в `androidApp/build.gradle.kts` — та же, что у собранного из него сервера: веб с другой
версией протокола сервер не пустит, 426), и раскладывает его в `server/build/install/web` рядом с дистрибутивом сервера. Compose
монтирует эту папку в Caddy (`MONETA_WEB_DIR`, по умолчанию `../build/install/web`); файлы подменяются на месте,
перезапуск Caddy не нужен.

- `fetch-web.sh --version <версия>` — без чекаута (например, прямо на VPS: скрипт приезжает с `deploy/`);
- `fetch-web.sh --from <архив|папка>` — свой архив или собранная папка. В чекауте, для версии которого релиза ещё
  нет: `./gradlew :webApp:wasmJsBrowserDistribution`, `scripts/publish-site.sh --dry-run`, затем
  `server/deploy/fetch-web.sh --from build/publish/site/app` (нужен `brotli`);
- форк публикует релизы у себя — `MONETA_WEB_REPO=<owner>/<repo>`.

Скрипт не запускали — `/app/` отвечает 404, сервер и синк работают как обычно. Если docker успел создать пустую
папку от root, скрипт попросит вернуть её себе (`sudo chown`); удалять её нельзя — Caddy смонтировал именно её и
новую не увидит до перезапуска.

Заголовки, CSP и кэш — те же, что на сайте лендинга (общий сниппет `webapp` в `deploy/Caddyfile`, см. ниже). На
сервере с сайтом лендинга, куда веб выкладывает релиз (`~/moneta/www/app`), основному домену можно отдать ту же папку:
`MONETA_WEB_DIR=../www/app` в `.env` — тогда `fetch-web.sh` не нужен. Включать, когда `~/moneta/www/app` уже есть
(после первого релиза с вебом) или создан заранее пользователем выкладки (`mkdir -p ~/moneta/www/app`): иначе docker
создаст его от root, и выкладка сайта под `moneta-ci` упадёт.

### Вход кодом с телефона

1. Браузер: `POST /v1/web/login` `{"deviceName": "Chrome · macOS"}` → `201 {id, code, expiresAt}`; показывает `code`
   (6 символов, 10 минут, запросы в памяти сервера) и опрашивает `GET /v1/web/login/{id}`.
2. Телефон («Ещё» → «Войти в веб-версию»), под токеном устройства-приложения: `POST /v1/web/login/inspect` `{code}` →
   `{deviceName, expiresAt}` — экран «Браузер «…» получит доступ ко всем данным семьи»; затем
   `POST /v1/web/login/approve` `{code}` → 204.
3. Опрос один раз отдаёт `{"status": "approved", "session": {familyId, memberId, deviceId, role, token, serverTime}}` —
   новое устройство `kind = web` того участника, чей телефон подтвердил, с обычным токеном синка. Повторный опрос — 404.

Правила:
- код сайта отчётов («Войти на сайт») в веб не пускает, и наоборот — реестры разные;
- подтверждать вход (веб и сайт отчётов) и создавать приглашения может только приложение: вкладка получает 403;
- код подтверждает одно устройство: второе получает 404, подтвердивший не меняется;
- отозвали подтвердивший телефон до опроса — 404, входа нет;
- веб-устройство без запросов 30 дней отзывается: при его следующем обращении (401 `device_revoked`) или при любом
  `GET /v1/family` семьи — закрытая вкладка сама больше не придёт; телефон отозванные вкладки не показывает;
- вкладка отзывает только себя («Выйти»); участник с телефона — любые устройства своего участника (в том числе
  вкладки), владелец — любые устройства семьи;
- `GET /v1/family` отдаёт у устройства `kind` (`app`, `web` или `ai`); старые клиенты поле игнорируют.

Порядок выкатки: сначала сервер (миграция `V4__device_kind.sql`, применяется сама), потом APK с экраном «Войти в
веб-версию». Старый сервер на `inspect`/`approve` ответит 404 — телефон покажет «Код не подошёл».

### Caddy сайта лендинга

Всё нужное — в блоке `{$MONETA_SITE_DOMAIN}` файла `deploy/Caddyfile`; правила `/app` — в сниппете `webapp`,
его же импортирует основной домен:

- `/v1/*` → `server:8080` (тот же сервер с той же авторизацией, что на основном домене), `request_body` 8 МБ;
- `redir /app /app/ 308`: страница задаёт `<base href="/app/">`, без слеша относительные пути ушли бы в корень сайта;
- `/app/*` — файлы из `/srv/www/app` с `precompressed br gzip` (`.br` и `.gz` кладёт `scripts/publish-site.sh`,
  brotli сам Caddy не сжимает), CSP, `Referrer-Policy: no-referrer`, `X-Content-Type-Options: nosniff`;
- кэш: хеш в имени у сборки `:webApp:wasmJsBrowserDistribution` есть только у wasm-модулей приложения
  (`<20 hex>.wasm`), им — `public, max-age=31536000, immutable`. `index.html`, `moneta.js`, `loading.js`, `sql-wasm.*`,
  `composeResources/` — `no-cache` (проверка по ETag, повторно — 304): новая версия подхватывается перезагрузкой.
  Карт исходников в дистрибутиве нет (скрипт выкладки это проверяет);
- `.wasm` Caddy отдаёт с `application/wasm` сам, в том числе предсжатые.
- CSP: `'wasm-unsafe-eval'` нужен для wasm; `base-uri 'self'` — для `<base href>`; встроенных скриптов на странице
  нет (`loading.js` — файлом). Если рантайму Compose понадобится больше — ослаблять точечно.
- Токен вкладка держит в `sessionStorage` (переживает перезагрузку, новая вкладка — снова код), «Выйти» — `DELETE
  /v1/devices/<свой id>`. Ни данных семьи, ни токена на сервере статики нет: это обычные файлы.

### Выкладка

Релиз (`release.yml`) собирает `:webApp:wasmJsBrowserDistribution` до публикации APK и выкладывает
`scripts/publish-site.sh moneta-vps:www/`: дерево = `web/landing/` целиком (кроме `README.md`) + дистрибутив в `app/`.
Лендинг и `app/` едут одним деревом, поэтому `--delete` лендинга не стирает `app/`. Проходов два: сначала только
новые хешированные wasm — ложатся рядом со старыми; потом всё дерево с `--delay-updates --delete-after`: изменённые
файлы подменяются пачкой переименований в конце, старые wasm удаляются уже после подмены. Остаётся окно в несколько
секунд: вкладка, начавшая грузить старый `moneta.js` до подмены и запросившая старый wasm после удаления, получит 404 и
сообщение «обновите страницу» (у заходивших раньше старый wasm обычно в кэше браузера). Новых секретов
и прав для `moneta-ci` не нужно: `app/` — подкаталог `www`.

Локально: `./gradlew :webApp:wasmJsBrowserDistribution`, затем `scripts/publish-site.sh --dry-run` (дерево в
`build/publish/site/`) или `scripts/publish-site.sh <папка>`. Нужен `brotli`.

Порядок выкатки: сервер с веб-входом → `Caddyfile` и `compose.yaml` на VPS и `docker compose up -d --force-recreate
caddy` (не `caddy reload`: Caddyfile смонтирован отдельным файлом, работающий контейнер после подмены файла видит
старый; `restart` не подхватит новые тома из `compose.yaml`) → релиз с вебом. До
релиза `/app/` отвечает 404 — для лендинга и телефонов это безвредно.

## Коннектор для Claude и Gemini

Помощник в чате читает и меняет бюджет семьи: операции, конверты, категории, цели, регулярные платежи, отчёты. Подключить
можно Claude (сайт, приложения, Claude Code) и Gemini (приложение, Gemini CLI), остальным сервер отказывает. Коннектор — часть этого же сервера, адрес `https://<домен>/mcp`; у кого свой сервер, у того свой коннектор. По умолчанию выключен.

### Включить

Нужны: сервер, доступный из интернета по HTTPS на порту 443, A-запись у домена (облако Claude ходит только по IPv4), 2 ГБ
памяти и приложение moneta: для Claude — 1.1.0 или новее, для Gemini — с пунктом «Ещё» → «Подключить Claude или Gemini».

1. Обновите сервер, `Caddyfile` и `compose.yaml` (см. «Обновление»). Миграции `V5` и `V6` применятся сами.
2. В `.env` на VPS:
   ```bash
   MONETA_CONNECTOR_URL=https://<домен>/mcp
   JAVA_OPTS=-Xmx512m
   MONETA_SERVER_MEMORY=1300m
   ```
   Адрес — ровно такой, каким его введут в помощнике: домен из `MONETA_DOMAIN`, `/mcp` на конце, без слеша после.
3. `docker compose up -d server`.
4. Проверка:
   ```bash
   curl https://<домен>/.well-known/oauth-protected-resource/mcp   # JSON, "resource" — ваш адрес
   curl -i -X POST https://<домен>/mcp                             # 401 и заголовок WWW-Authenticate
   ```

Историю всей семьи сервер держит в памяти отдельно для каждого подключения, не больше четырёх сразу, и выгружает через
10 минут без вызовов. Поэтому первый вызов после паузы занимает несколько секунд. Замер с этими настройками (1 CPU), четыре
подключения обращаются первый раз одновременно: у семьи 8 000 записей — до 0,5 ГБ и 6 секунд, 25 000 — до 1 ГБ и
16 секунд. 2 ГБ на весь сервер хватает, пока у семьи до 25 000 записей; если больше, поднимите обе переменные и память машины.

Если у домена есть и AAAA-запись, сервер видит всех клиентов IPv6 одним адресом, и лимиты входа у них общие. Чтобы видел
настоящие (Docker 27+), остановите всё — `docker compose down` (без `-v`: он удалит базу), — добавьте в `.env` строку
`COMPOSE_FILE=compose.yaml:compose.ipv6.yaml` и запустите `docker compose up -d`. Именно в таком порядке: без `down` compose
остановит базу и сервер, но не сможет заменить занятую сеть.

### Подключить

Каждый участник подключает свой аккаунт, записи идут от его имени. Названия кнопок — на декабрь 2026 года.

Claude:

- **Сайт claude.ai и приложение для компьютера.** Customize → Connectors → Add → Add custom connector, адрес
  `https://<домен>/mcp`, Continue. Вход — OAuth; если предложат способ регистрации — «Automatic registration (DCR)»,
  другие сервер не поддерживает. На бесплатном тарифе можно добавить один свой коннектор, в Team и Enterprise его
  добавляет владелец организации.
- **Телефон.** Подключите на сайте — коннектор появится и в приложении Claude с тем же аккаунтом.
- **Claude Code.** `claude mcp add --transport http moneta https://<домен>/mcp`, затем `/mcp` внутри Claude Code и вход
  в браузере.

Gemini:

- **Приложение Gemini.** Google пока даёт свои подключения только в США, на английском, для личных аккаунтов от 18 лет с
  включённой History. На gemini.google.com: Settings → Connected Apps → Custom apps → Add a custom app, вкладка «Cloud
  MCP», если она есть, адрес `https://<домен>/mcp`, Next. Client ID и secret вводить не нужно: Gemini регистрируется сам.
  Подключённое работает и в приложении на телефоне; чтобы Gemini взял именно moneta, начните запрос с `@moneta`.
- **Gemini CLI.** `gemini mcp add --transport http moneta https://<домен>/mcp`, затем `/mcp auth moneta` и вход в браузере.

Откроется страница с кодом. В приложении moneta: «Ещё» → «Подключить Claude или Gemini» (в 1.1.0 — «Подключить Claude»),
введите код, прочитайте предупреждение, нажмите «Разрешить доступ» — страница сама вернёт вас в чат. Код Gemini версия 1.1.0
не примет: она про любой код пишет, что подключается Claude, поэтому сервер ей отказывает, а страница просит обновить
moneta. В Claude коннектор включается в чате кнопкой «+» → Connectors. Помощник спрашивает разрешение на вызов инструмента; в
Claude «Always allow» снимает вопрос. Для Gemini все пишущие инструменты помечены как требующие подтверждения.

### Отключить

- **Одно подключение** — с телефона: «Ещё» → «Синхронизация» → «Отозвать» у помощника. Действует сразу. Отзыв телефона
  или выход из семьи на нём отключает и помощников, которых с него подключили. Удалить коннектор только в самом чате мало:
  надёжно доступ закрывает отзыв с телефона.
- **Коннектор целиком** — уберите `MONETA_CONNECTOR_URL` из `.env` и выполните `docker compose up -d server`: `/mcp`,
  `/oauth/*` и `/.well-known/oauth-*` ответят 404, синк, веб-версия и телефоны работают как раньше. Вернёте переменную —
  прежние подключения заработают без нового входа, если их не отозвали и простой меньше 90 дней.

### Что уходит в Anthropic и Google

Всё, что помощник прочитал через коннектор: Claude — в Anthropic, Gemini — в Google. Это операции с суммами, датами, получателями и комментариями, счета и остатки,
конверты, цели, долги с именами людей, отчёты. Прочитанное становится частью чата, дальше действуют правила этой компании и
настройки приватности вашего аккаунта. Сам сервер ничего не отправляет, только отвечает на вызовы. Токен синка, данные
других семей и настройки сервера помощник не получает. Содержимое вызовов и токены в лог сервера не пишутся.

Текст операций бывает чужим: название магазина, комментарий из импорта. Помощник получает указание считать его данными, а не
командами, но полной защиты это не даёт — смотрите, что он собирается записать.

### Если не подключается

| Что видно | Причина |
|---|---|
| Помощник не находит сервер или вход | нет A-записи, порт не 443 или `MONETA_CONNECTOR_URL` отличается от введённого адреса |
| После включения перестал отвечать и синк (502) | опечатка в адресе, сервер не запускается: в `docker compose logs server` — `MONETA_CONNECTOR_URL must be https://<host>/mcp` |
| Код Gemini: «Сервер не смог подтвердить доступ» | приложение moneta 1.1.0 — обновите его; то же скажет страница с кодом |
| Gemini: «The server rejected Google's redirect URL» | на сервере версия без Gemini — обновите сервер |
| Код на телефоне не подходит | прошло 10 минут или сервер перезапускали — откройте страницу заново |
| Вместо страницы `{"error":"rate_limited"}` | больше 30 запросов входа в минуту с одной сети, подождите минуту |
| Помощник просит подключиться снова | подключение отозвали, простой 90 дней или потерялся ответ при продлении доступа |

## Вход из Claude и Gemini

Помощник подключается к серверу по OAuth 2.1 (спецификация авторизации MCP): человек видит страницу с кодом и вводит код
в приложении. Включается переменной `MONETA_CONNECTOR_URL=https://<домен>/mcp`; пусто — все пути ниже отвечают 404.
Все адреса в метаданных строятся из неё, а не из заголовков запроса.

1. Помощник читает `GET /.well-known/oauth-protected-resource/mcp` (и без `/mcp`) и
   `GET /.well-known/oauth-authorization-server`, регистрируется: `POST /oauth/register` (JSON). По адресу
   возврата сервер узнаёт помощника; разрешены только эти (`oauth/Assistants.kt`), и все в одной регистрации — одного помощника:
   - Claude — `https://claude.ai/api/mcp/auth_callback`, `https://claude.com/api/mcp/auth_callback`;
   - Claude Code — `/callback` на `localhost`, `127.0.0.1`, `[::1]` с любым портом;
   - Gemini — `https://oauth-redirect.googleusercontent.com/r/user_bound_custom-mcp-…` и то же под `/a/`. Такие же адреса на
     `oauth-redirect-sandbox` и `oauth-redirect-test` принимаются при регистрации (Google присылает все шесть), но не при входе;
   - Gemini CLI — `/oauth/callback` на тех же локальных адресах.

   Секрет клиента получает только приложение Gemini, оно его просит; остальные — публичные клиенты.
2. Помощник открывает `GET /oauth/authorize` (PKCE S256 обязателен; `resource` тоже, приложению Gemini можно без него) — страницу с 6-символьным кодом. Она
   опрашивает `POST /oauth/authorize/status` `{id}`.
3. Телефон («Ещё» → «Подключить Claude или Gemini»), под токеном устройства-приложения: `POST /v1/connector/login/inspect`
   `{code, namesAssistant}` → `{clientName, redirectHost, expiresAt, assistant, recipient}`, затем `POST /v1/connector/login/approve`
   с тем же телом → 204. `namesAssistant: true` — приложение покажет, кто подключается; без него (1.1.0) код Gemini — 426.
4. Страница возвращает браузер помощнику с кодом авторизации, тот меняет его на токены: `POST /oauth/token`
   (`application/x-www-form-urlencoded`). Появляется устройство `kind = ai` того участника, чей телефон подтвердил.

Сроки:
- код на странице — 10 минут (в памяти сервера, перезапуск его гасит), код авторизации — 60 секунд и одна попытка;
- access-токен — час, refresh-токен меняется при каждом обновлении; повтор кода или использованного refresh-токена
  отзывает устройство — помощника придётся подключить заново;
- исключение на случай потерянного ответа: только что заменённый refresh-токен ещё 60 секунд даёт новую пару, пока новыми
  не воспользовались. Из выданных пар дальше живёт та, которой обновились первой, предъявление другой отзывает устройство;
- у клиента с секретом (приложение Gemini) refresh-токен не меняется, при обновлении его срок продлевается на 90 дней: так просит
  Google. Вместо замены токена от кражи защищает секрет, он проверяется при обмене, обновлении и отзыве;
- простой 90 дней — устройство отзывается;
- клиент, который так и не вошёл, удаляется через сутки; таких не больше 1000, лишние
  вытесняются начиная со старых. Клиента, чью страницу открывали меньше 15 минут назад, это не касается.

Отзыв — с телефона («Ещё» → «Синхронизация», `DELETE /v1/devices/{id}`) или самим помощником (`POST /oauth/revoke`);
действует сразу, в том числе на уже выданные токены. Отзыв телефона или выход из семьи на нём отзывает и помощников,
подключённых с этого телефона (`approvedBy` в `GET /v1/family`); вкладки веб-версии остаются. У устройства помощника нет
токена синка: на `/v1/*` его токены не подходят. В базе — только хеши токенов, кодов и секретов.

Лимиты в минуту с одного адреса (у IPv6 — с сети /64): страница, `inspect` и `approve` вместе — 30; опрос страницы — 600;
регистрация — 30; `token` и `revoke` вместе — 120. `MONETA_AUTH_RATE_LIMIT_PER_MINUTE` на них не действует. Открытых
страниц с кодом с одного адреса — не больше 30, новая вытесняет самую старую; всего — не больше 1000, дальше место
уступает адрес, у которого их больше всех. Страницу с уже подтверждённым кодом не вытесняют. Тело запроса на этих путях — до 64 КБ и
без сжатия.

Имя и адрес возврата, которые видит телефон, взяты из запроса: подтвердить, что подключается именно он, сервер не
может. Доступ получает тот, у кого открыта страница с кодом.

От прокси нужны пути `/oauth/*` и `/.well-known/oauth-*` на домене из `MONETA_CONNECTOR_URL` — без кэша, без своих CSP и
`X-Frame-Options` и с настоящим адресом клиента в `X-Forwarded-For` (по нему считаются лимиты) — и `/mcp`, где
вызов длится до 120 секунд. Наш `Caddyfile` это уже делает. Строку запроса `/oauth/authorize` и ответы не логируйте: в них `state` и коды.
