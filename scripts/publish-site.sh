#!/usr/bin/env bash
# Выкладка сайта лендинга вместе с веб-версией в app/.
#
# Использование:
#   scripts/publish-site.sh --dry-run        — только собрать дерево сайта в build/publish/site/
#   scripts/publish-site.sh <куда>           — собрать и выложить (rsync: moneta-vps:www/ или локальная папка)
#
# Дистрибутив веба должен быть собран заранее: ./gradlew :webApp:wasmJsBrowserDistribution.
# Дерево = web/landing/ целиком (кроме README.md) + дистрибутив в app/ с .br и .gz рядом (Caddy отдаёт их
# через precompressed). Лендинг и app/ едут одним деревом, поэтому --delete лендинга не стирает app/.
# Выкладка в два прохода, чтобы открытая вкладка не получила новую страницу без её файлов:
#   1) без --delete и без входов (app/index.html, app/moneta.js): новые хешированные wasm ложатся рядом со старыми;
#   2) с --delete: подменяются входы, удаляются старые wasm и всё, чего нет в дереве.
# rsync пишет каждый файл во временный и переименовывает, поэтому файл подменяется атомарно. Работает под rrsync.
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
for wasm in $(grep -o '[0-9a-f]\{16,\}\.wasm' "$DIST/moneta.js" | sort -u); do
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

rsync -rlt -O --exclude '/app/index.html*' --exclude '/app/moneta.js*' "$SITE/" "$DEST"
rsync -rlt -O --delete "$SITE/" "$DEST"
echo "Сайт выложен"
