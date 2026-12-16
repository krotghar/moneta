#!/usr/bin/env bash
# Выкладка сайта лендинга вместе с веб-версией в app/.
#
# Использование:
#   scripts/publish-site.sh --dry-run        — только собрать дерево сайта в build/publish/site/
#   scripts/publish-site.sh <куда>           — собрать и выложить: удалённый каталог www/ (moneta-vps:www/) или
#                                              локальная папка — пустая или с уже выложенным сайтом (app/index.html)
#
# Дистрибутив веба должен быть собран заранее: ./gradlew :webApp:wasmJsBrowserDistribution.
# Дерево = web/landing/ целиком (кроме README.md) + дистрибутив в app/ с .br и .gz рядом (Caddy отдаёт их
# через precompressed). Лендинг и app/ едут одним деревом, поэтому --delete лендинга не стирает app/.
# Выкладка в два прохода, чтобы открытая вкладка не получила страницу без её файлов:
#   1) только новые хешированные wasm приложения — ложатся рядом со старыми;
#   2) всё дерево: --delay-updates подменяет изменённые файлы пачкой переименований в конце, --delete-after удаляет
#      старые wasm и всё, чего нет в дереве, уже после подмены.
# Работает под rrsync.
set -euo pipefail

usage() {
    echo "Использование: scripts/publish-site.sh --dry-run | <куда>" >&2
    exit 2
}

DRY_RUN=0
DEST=""
for arg in "$@"; do
    case "$arg" in
        --dry-run) DRY_RUN=1 ;;
        -*) usage ;;
        *)
            [[ -z "$DEST" ]] || usage
            DEST="$arg"
            ;;
    esac
done
if [[ $DRY_RUN == 1 ]]; then
    [[ -z "$DEST" ]] || usage
else
    [[ -n "$DEST" ]] || usage
    # --delete во втором проходе: назначение должно быть именно каталогом сайта, а не, скажем, корнем с updates/.
    if [[ "$DEST" =~ ^[^/]+: ]]; then
        [[ "$DEST" =~ ^[^/]+:(.*/)?www/?$ ]] || {
            echo "Удалённое назначение должно быть каталогом www/ (например, moneta-vps:www/)" >&2
            exit 1
        }
    else
        mkdir -p "$DEST"
        DEST="$(cd "$DEST" && pwd)"
        [[ -z "$(ls -A "$DEST")" || -f "$DEST/app/index.html" ]] || {
            echo "Локальная папка должна быть пустой или с уже выложенным сайтом (app/index.html)" >&2
            exit 1
        }
    fi
    DEST="${DEST%/}/"
fi

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

LANDING="web/landing"
DIST="webApp/build/dist/wasmJs/productionExecutable"
SITE="build/publish/site"

[[ -f "$DIST/index.html" && -f "$DIST/moneta.js" ]] || {
    echo "Нет дистрибутива веба в $DIST: ./gradlew :webApp:wasmJsBrowserDistribution" >&2
    exit 1
}
[[ ! -e "$LANDING/app" ]] || { echo "В $LANDING есть app/ — этот путь занят веб-версией" >&2; exit 1; }
# Хешированные имена — 20 hex (webpack); их же Caddy кэширует навсегда.
HASHED_WASM="$(printf '[0-9a-f]%.0s' {1..20}).wasm"
WASM_REFS="$(grep -o '[0-9a-f]\{20\}\.wasm' "$DIST/moneta.js" | sort -u || true)"
[[ -n "$WASM_REFS" ]] || { echo "В moneta.js нет ссылок на хешированные wasm — сменился формат сборки?" >&2; exit 1; }
for wasm in $WASM_REFS; do
    [[ -f "$DIST/$wasm" ]] || { echo "moneta.js ссылается на $wasm, его нет в дистрибутиве" >&2; exit 1; }
done
if find "$DIST" -name '*.map' | grep -q .; then
    echo "В дистрибутиве есть карты исходников (*.map)" >&2
    exit 1
fi

rm -rf "$SITE"
mkdir -p "$SITE/app"
rsync -a --exclude README.md "$LANDING/" "$SITE/"
rsync -a "$DIST/" "$SITE/app/"

# Предсжатые копии; mtime как у исходного файла — чтобы rsync не перекладывал неизменившееся.
find "$SITE/app" -type f \( -name '*.wasm' -o -name '*.js' -o -name '*.html' -o -name '*.ttf' -o -name '*.txt' \) |
    while read -r file; do
        brotli -q 11 -f -o "$file.br" "$file"
        gzip -9 -n -c "$file" > "$file.gz"
        touch -r "$file" "$file.br" "$file.gz"
    done

echo "Дерево сайта: $SITE — $(find "$SITE" -type f | wc -l | tr -d ' ') файлов, $(du -sh "$SITE" | cut -f 1)"
echo "app/: $(du -sh "$SITE/app" | cut -f 1), из них .br: $(find "$SITE/app" -name '*.br' -exec cat {} + | wc -c | tr -d ' ') байт"
[[ $DRY_RUN == 0 ]] || exit 0

rsync -rlt -O --include '/app/' --include "/app/$HASHED_WASM*" --exclude '*' "$SITE/" "$DEST"
rsync -rlt -O --delay-updates --delete-after "$SITE/" "$DEST"
echo "Сайт выложен"
