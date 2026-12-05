#!/usr/bin/env bash
# Забирает новые баг-репорты с формы issue.<домен> и складывает их локально.
#
# Использование:
#   scripts/fetch-reports.sh              — скачать отчёты новее последнего забранного и напечатать список
#   scripts/fetch-reports.sh --delete <N> — удалить отчёт N на сервере и локально
#
# Настройки — файл ${MONETA_REPORTS_ENV:-$HOME/.moneta-private/reports.env} (вне git), переменные:
#   MONETA_REPORTS_URL       — базовый https-адрес сервера синхронизации;
#   MONETA_BOOTSTRAP_SECRET  — секрет бутстрапа (тот же, что в .env на VPS).
# Отчёты — в ${MONETA_REPORTS_DIR:-$HOME/.moneta-private/reports}/<N>/: report.json, screenshot-<n>.<ext> и video-<n>.<ext>;
# номер последнего забранного — в .last-id там же.
set -euo pipefail

usage() {
    echo "Использование: scripts/fetch-reports.sh [--delete <номер>]" >&2
    exit 2
}

DELETE_ID=""
case "${1:-}" in
    "") ;;
    --delete)
        [[ "${2:-}" =~ ^[0-9]+$ && $# -eq 2 ]] || usage
        DELETE_ID="$2"
        ;;
    *) usage ;;
esac

command -v jq >/dev/null || { echo "Нужен jq" >&2; exit 1; }

ENV_FILE="${MONETA_REPORTS_ENV:-$HOME/.moneta-private/reports.env}"
if [[ ! -f "$ENV_FILE" ]]; then
    echo "Нет файла настроек (MONETA_REPORTS_ENV или ~/.moneta-private/reports.env)" >&2
    exit 1
fi
# shellcheck disable=SC1090
source "$ENV_FILE"
for var in MONETA_REPORTS_URL MONETA_BOOTSTRAP_SECRET; do
    if [[ -z "${!var:-}" ]]; then
        echo "В файле настроек не задана переменная $var" >&2
        exit 1
    fi
done
BASE_URL="${MONETA_REPORTS_URL%/}"
# Секрет бутстрапа открытым текстом не отправляем.
if [[ ! "$BASE_URL" =~ ^https:// && ! "$BASE_URL" =~ ^http://(localhost|127\.0\.0\.1)(:[0-9]+)?$ ]]; then
    echo "MONETA_REPORTS_URL должен начинаться с https:// (http — только для localhost)" >&2
    exit 1
fi
OUT_DIR="${MONETA_REPORTS_DIR:-$HOME/.moneta-private/reports}"
mkdir -p "$OUT_DIR"

# Секрет — через файл заголовков, чтобы не светился в списке процессов.
HEADERS="$(mktemp)"
trap 'rm -f "$HEADERS"' EXIT
chmod 600 "$HEADERS"
printf 'X-Bootstrap-Secret: %s\n' "$MONETA_BOOTSTRAP_SECRET" > "$HEADERS"

api() {
    curl -sS --fail-with-body -H @"$HEADERS" "$@"
}

if [[ -n "$DELETE_ID" ]]; then
    status="$(curl -sS -H @"$HEADERS" -X DELETE -o /dev/null -w '%{http_code}' "$BASE_URL/v1/reports/$DELETE_ID")"
    if [[ "$status" != "204" && "$status" != "404" ]]; then
        echo "Сервер ответил $status" >&2
        exit 1
    fi
    rm -rf "${OUT_DIR:?}/$DELETE_ID"
    echo "Отчёт №$DELETE_ID удалён"
    exit 0
fi

LAST_FILE="$OUT_DIR/.last-id"
last="$(cat "$LAST_FILE" 2>/dev/null || echo 0)"
[[ "$last" =~ ^[0-9]+$ ]] || last=0
count=0

while :; do
    page="$(api "$BASE_URL/v1/reports?since=$last")"
    size="$(jq '.reports | length' <<<"$page")"
    [[ "$size" -gt 0 ]] || break
    for i in $(seq 0 $((size - 1))); do
        report="$(jq ".reports[$i]" <<<"$page")"
        id="$(jq -r '.id' <<<"$report")"
        dir="$OUT_DIR/$id"
        mkdir -p "$dir"
        printf '%s\n' "$report" > "$dir/report.json"
        while read -r n mime; do
            [[ -n "$n" ]] || continue
            ext="${mime#image/}"
            [[ "$ext" == "jpeg" ]] && ext="jpg"
            api -o "$dir/screenshot-$n.$ext" "$BASE_URL/v1/reports/$id/screenshots/$n"
        done < <(jq -r '.screenshots[] | "\(.n) \(.mime)"' <<<"$report")
        while read -r n mime; do
            [[ -n "$n" ]] || continue
            case "$mime" in
                video/mp4) ext="mp4" ;;
                video/quicktime) ext="mov" ;;
                video/webm) ext="webm" ;;
                video/3gpp) ext="3gp" ;;
                *) ext="bin" ;;
            esac
            # 404 — видео уже нет на сервере: предупреждаем и идём дальше; любой другой сбой — выход до записи .last-id.
            status="$(curl -sS -H @"$HEADERS" -o "$dir/video-$n.$ext" -w '%{http_code}' "$BASE_URL/v1/reports/$id/videos/$n")"
            if [[ "$status" == "404" ]]; then
                rm -f "$dir/video-$n.$ext"
                echo "Предупреждение: видео $n отчёта №$id не найдено на сервере" >&2
            elif [[ "$status" != "200" ]]; then
                rm -f "$dir/video-$n.$ext"
                echo "Сервер ответил $status на видео $n отчёта №$id" >&2
                exit 1
            fi
        done < <(jq -r '(.videos // [])[] | "\(.n) \(.mime)"' <<<"$report")
        # Управляющие символы из текста отчёта в терминал не пускаем.
        jq -r '
            def clean: gsub("[\u0001-\u001f\u007f-\u009f]"; "");
            "№\(.id) · \(.createdAt / 1000 | floor | strflocaltime("%Y-%m-%d %H:%M"))"
            + " · \(.reporter | clean)"
            + (if .appVersion == "" then "" else " · \(.appVersion | clean)" end)
            + (if (.screenshots | length) > 0 then " · скриншотов: \(.screenshots | length)" else "" end)
            + (if ((.videos // []) | length) > 0 then " · видео: \(.videos | length)" else "" end)
            + "\n   " + (.what | split("\n")[0] | clean | if length > 100 then .[0:100] + "…" else . end)
        ' <<<"$report"
        last="$id"
        echo "$last" > "$LAST_FILE"
        count=$((count + 1))
    done
done

if [[ "$count" -eq 0 ]]; then
    echo "Новых отчётов нет"
else
    echo "Новых отчётов: $count — в $OUT_DIR"
fi
