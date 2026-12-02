# Сервер синхронизации moneta

Ktor + Postgres. Хранит семью (участники, устройства), слитое состояние записей и курсы валют (ЦБА, рыночные,
банки), раз в несколько часов докачивает курсы. Протокол — модуль `sync:protocol`; клиент синхронизации пока не
написан, сервер проверяется тестами и сценарием «два устройства».

Эндпоинты: `/v1/health`, `/v1/families`, `/v1/join`, `/v1/family`, `/v1/invites`, `/v1/devices/{id}`,
`/v1/sync/push`, `/v1/sync/pull`, `/v1/rates`, `/v1/families/{familyId}/owner-invites`. Токен устройства —
заголовок `Authorization: Bearer <token>`; в базе хранится только SHA-256 токена и кода приглашения.

## Локальный запуск (Docker)

Нужны Docker с compose plugin и JDK 17+. Образ содержит только рантайм, поэтому дистрибутив собирается на хосте
(сборка внутри Docker не работает: конфигурация Gradle поднимает Android-модули).

```bash
./gradlew :server:installDist
cp server/deploy/.env.example server/deploy/.env
# заполнить server/deploy/.env: POSTGRES_PASSWORD и MONETA_BOOTSTRAP_SECRET (openssl rand -base64 32)
docker compose -f server/deploy/compose.yaml up --build -d
curl http://127.0.0.1:8080/v1/health        # напрямую, порт слушает только localhost
curl -k https://localhost/v1/health         # через Caddy, внутренний сертификат
```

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
(true), `MONETA_INVITE_TTL_HOURS` (24), `MONETA_AUTH_RATE_LIMIT_PER_MINUTE` (10 запросов в минуту на IP для
`/v1/families`, `/v1/join`, owner-invites). Миграции Flyway применяются на старте.

## Деплой на VPS

1. Сервер: 1 vCPU / 1 ГБ RAM, Ubuntu LTS, Docker Engine с compose plugin. Откройте только 22, 80 и 443
   (`ufw allow 22,80,443/tcp`, `ufw enable`); порт 8080 слушает только `127.0.0.1`, Postgres наружу не публикуется.
2. DNS: A-запись домена (`<домен>`) на адрес VPS. Caddy сам получит сертификат Let's Encrypt, HTTP перенаправляется
   на HTTPS.
3. На своей машине соберите дистрибутив и скопируйте файлы:
   ```bash
   ./gradlew :server:installDist
   rsync -a server/deploy/ <пользователь>@<домен>:moneta/deploy/
   rsync -a server/build/install/server/ <пользователь>@<домен>:moneta/build/install/server/
   ```
   Образ собирается из `moneta/build/install/server`, поэтому на VPS каталоги должны лежать рядом: `moneta/deploy`
   и `moneta/build/install/server`.
4. На VPS: `cd moneta/deploy && cp .env.example .env`, заполните `MONETA_DOMAIN=<домен>`, `POSTGRES_PASSWORD`,
   `MONETA_BOOTSTRAP_SECRET` (`openssl rand -base64 32`), права `chmod 600 .env`. `.env` не копируйте обратно и не
   коммитьте.
5. Запуск: `docker compose up -d --build`; проверка: `curl https://<домен>/v1/health`.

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
устройство отзовите с нового: `DELETE /v1/devices/<id>` (последнее активное устройство владельца отозвать нельзя).

### Обновление

Соберите новый дистрибутив (`./gradlew :server:installDist`), `rsync` в `moneta/build/install/server/`, на VPS
`docker compose up -d --build`. Миграции применятся сами.

### Бэкап

Ежедневно по cron, хранить вне VPS:

```bash
docker compose -f moneta/deploy/compose.yaml exec -T postgres pg_dump -U moneta moneta | gzip > moneta-$(date +%F).sql.gz
```

Восстановление: пустая база, `gunzip -c moneta-<дата>.sql.gz | docker compose exec -T postgres psql -U moneta moneta`.
В бэкапе нет открытых токенов (только хеши); `.env` храните отдельно.
