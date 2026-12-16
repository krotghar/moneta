#!/usr/bin/env bash
# Веб-версия для Caddy основного домена (/app): готовый архив из GitHub Release той же версии, что сервер.
#
# Использование:
#   server/deploy/fetch-web.sh                      — версия из androidApp/build.gradle.kts этого чекаута
#   server/deploy/fetch-web.sh --version 0.7.0      — явная версия (например, на VPS, где чекаута нет)
#   server/deploy/fetch-web.sh --from <архив|папка> — свой архив moneta-web-*.tar.gz или собранная папка app/
#                                                     (чекаут без релиза: build/publish/site/app после
#                                                     scripts/publish-site.sh --dry-run)
#
# Кладёт файлы в ../build/install/web рядом с этим скриптом — рядом с дистрибутивом сервера (в репозитории это
# server/build/install/web, на VPS — moneta/build/install/web). Compose монтирует эту папку в Caddy
# (MONETA_WEB_DIR). Содержимое подменяется на месте — Caddy подхватывает новую версию без перезапуска.
# Репозиторий релизов — MONETA_WEB_REPO (по умолчанию krotghar/moneta), для форков.
set -euo pipefail

usage() {
    echo "Использование: fetch-web.sh [--version <версия> | --from <архив.tar.gz|папка>]" >&2
    exit 2
}

VERSION=""
FROM=""
while [[ $# -gt 0 ]]; do
    case "$1" in
        --version) [[ $# -ge 2 && -z "$FROM" ]] || usage; VERSION="$2"; shift 2 ;;
        --from) [[ $# -ge 2 && -z "$VERSION" ]] || usage; FROM="$2"; shift 2 ;;
        *) usage ;;
    esac
done

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEST="$HERE/../build/install/web"
REPO="${MONETA_WEB_REPO:-krotghar/moneta}"

if [[ -n "$FROM" ]]; then
    FROM="$(cd "$(dirname "$FROM")" && pwd)/$(basename "$FROM")"
elif [[ -z "$VERSION" ]]; then
    GRADLE="$HERE/../../androidApp/build.gradle.kts"
    [[ -f "$GRADLE" ]] || { echo "Не чекаут репозитория: укажите --version <версия сервера>" >&2; exit 1; }
    VERSION="$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' "$GRADLE")"
fi
if [[ -z "$FROM" ]]; then
    [[ "$VERSION" =~ ^[0-9]+(\.[0-9]+)*$ ]] || { echo "Непонятная версия: '$VERSION'" >&2; exit 1; }
    [[ "$REPO" =~ ^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$ ]] || { echo "MONETA_WEB_REPO — owner/repo" >&2; exit 1; }
fi

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
mkdir "$TMP/web"

if [[ -n "$FROM" && -d "$FROM" ]]; then
    cp -R "$FROM/." "$TMP/web/"
else
    ARCHIVE="$FROM"
    if [[ -z "$ARCHIVE" ]]; then
        URL="https://github.com/$REPO/releases/download/v$VERSION/moneta-web-$VERSION.tar.gz"
        echo "Скачиваю $URL"
        ARCHIVE="$TMP/web.tar.gz"
        curl -fsSL --proto '=https' --retry 3 -o "$ARCHIVE" "$URL" || {
            echo "Нет архива веба для версии $VERSION. Релизы с веб-версией — начиная с первой версии с /app;" >&2
            echo "в чекауте без релиза соберите веб сами: ./gradlew :webApp:wasmJsBrowserDistribution &&" >&2
            echo "scripts/publish-site.sh --dry-run && server/deploy/fetch-web.sh --from build/publish/site/app" >&2
            exit 1
        }
    fi
    [[ -f "$ARCHIVE" ]] || { echo "Нет файла $ARCHIVE" >&2; exit 1; }
    # Только относительные пути внутри архива. Список — файлом: с pipefail grep -q на первом совпадении оборвал бы
    # tar (SIGPIPE), и проверка прошла бы.
    tar -tzf "$ARCHIVE" > "$TMP/list"
    if grep -Eq '^/|(^|/)\.\.(/|$)' "$TMP/list"; then
        echo "В архиве пути вне папки — не распаковываю" >&2
        exit 1
    fi
    tar -xzf "$ARCHIVE" --no-same-owner -C "$TMP/web"
fi

# Только файлы и каталоги: по симлинку Caddy отдал бы что угодно из своего контейнера (там и TLS-ключи).
if [[ -n "$(find "$TMP/web" ! -type f ! -type d -print -quit)" ]]; then
    echo "В веб-версии есть ссылки или особые файлы — не раскладываю" >&2
    exit 1
fi

[[ -f "$TMP/web/index.html" && -f "$TMP/web/moneta.js" ]] || {
    echo "Это не веб-версия: нет index.html и moneta.js в корне" >&2
    exit 1
}

mkdir -p "$DEST"
[[ -w "$DEST" ]] || {
    # Не удалять: Caddy смонтировал именно эту папку и новую не увидит до перезапуска.
    echo "Нет прав на $DEST (её мог создать docker от root до первого запуска скрипта):" >&2
    echo "sudo chown \"\$(id -u):\$(id -g)\" $DEST" >&2
    exit 1
}
rsync -a --delete-after --delay-updates "$TMP/web/" "$DEST/"
echo "Веб-версия ${VERSION:-из $FROM} — в $(cd "$DEST" && pwd)"
