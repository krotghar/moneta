#!/usr/bin/env bash
# Публикация Android-обновления на VPS: сборка подписанного release-APK, android.json и загрузка.
#
# Использование:
#   scripts/publish-android.sh [--dry-run] <файл-изменений>
#
# <файл-изменений> — текстовый файл, одна строка = один пункт списка изменений.
# --dry-run — собрать APK и android.json в build/publish/, ничего не загружая (без ssh/rsync/curl).
#
# Настройки — переменные окружения или файл ${MONETA_PUBLISH_ENV:-$HOME/.moneta-private/publish.env} (вне git):
#   MONETA_PUBLISH_SSH  — ssh-хост или алиас VPS;
#   MONETA_PUBLISH_DIR  — каталог обновлений на VPS (например, moneta/updates), должен существовать;
#   MONETA_PUBLISH_URL  — базовый https-адрес, по которому раздаётся каталог.
# minVersionCode манифеста — из androidApp/min-version-code: клиенты ниже этой версии блокируются до обновления.
# Ключ подписи (keystore.properties) скрипт не читает: его подхватывает Gradle. Сертификат APK сверяется с
# отпечатком в web/landing/.well-known/assetlinks.json. На VPS — только rsync (работает и под rrsync).
set -euo pipefail

usage() {
    echo "Использование: scripts/publish-android.sh [--dry-run] <файл-изменений>" >&2
    exit 2
}

DRY_RUN=0
CHANGES_FILE=""
for arg in "$@"; do
    case "$arg" in
        --dry-run) DRY_RUN=1 ;;
        -*) usage ;;
        *)
            [[ -z "$CHANGES_FILE" ]] || usage
            CHANGES_FILE="$arg"
            ;;
    esac
done
[[ -n "$CHANGES_FILE" && -f "$CHANGES_FILE" ]] || usage
# Абсолютный путь — до смены каталога.
CHANGES_FILE="$(cd "$(dirname "$CHANGES_FILE")" && pwd)/$(basename "$CHANGES_FILE")"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

ENV_FILE="${MONETA_PUBLISH_ENV:-$HOME/.moneta-private/publish.env}"
if [[ -f "$ENV_FILE" ]]; then
    # shellcheck disable=SC1090
    source "$ENV_FILE"
fi
for var in MONETA_PUBLISH_SSH MONETA_PUBLISH_DIR MONETA_PUBLISH_URL; do
    if [[ -z "${!var:-}" ]]; then
        echo "Не задана переменная $var (окружение или файл MONETA_PUBLISH_ENV / ~/.moneta-private/publish.env)" >&2
        exit 1
    fi
done
BASE_URL="${MONETA_PUBLISH_URL%/}"

APK_DIR="androidApp/build/outputs/apk/release"
# Чтобы не подхватить APK и метаданные прошлой сборки.
rm -rf "$APK_DIR"
./gradlew :androidApp:assembleRelease

if [[ ! -f "$APK_DIR/output-metadata.json" ]]; then
    echo "Нет $APK_DIR/output-metadata.json после сборки" >&2
    exit 1
fi
# versionCode, versionName и имя APK — из метаданных сборки, а не из исходников.
read -r VERSION_CODE VERSION_NAME APK_FILE < <(python3 -c '
import json, sys
with open(sys.argv[1], encoding="utf-8") as f:
    element = json.load(f)["elements"][0]
print(element["versionCode"], element["versionName"], element["outputFile"])
' "$APK_DIR/output-metadata.json")
APK="$APK_DIR/$APK_FILE"

MIN_VERSION_CODE="$(tr -d '[:space:]' < androidApp/min-version-code)"
if ! [[ "$MIN_VERSION_CODE" =~ ^[1-9][0-9]*$ ]] || (( MIN_VERSION_CODE < 1 || MIN_VERSION_CODE > VERSION_CODE )); then
    echo "androidApp/min-version-code должен быть целым от 1 до versionCode сборки ($VERSION_CODE)" >&2
    exit 1
fi
if [[ "$APK_FILE" == *unsigned* || ! -f "$APK" ]]; then
    echo "release-ключ не найден: собран неподписанный APK (положите keystore.properties в папку подписи)" >&2
    exit 1
fi

SDK="${ANDROID_HOME:-}"
if [[ -z "$SDK" && -f local.properties ]]; then
    SDK="$(sed -n 's/^sdk\.dir=//p' local.properties | head -n 1)"
fi
BUILD_TOOLS="$(ls -1d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -n 1 || true)"
if [[ -z "$BUILD_TOOLS" || ! -x "$BUILD_TOOLS/apksigner" ]]; then
    echo "apksigner не найден: задайте ANDROID_HOME или sdk.dir" >&2
    exit 1
fi
# Вывод --print-certs (DN сертификата) в лог не попадает: сверяется только SHA-256 с assetlinks.json.
CERTS="$("$BUILD_TOOLS/apksigner" verify --print-certs "$APK")"
python3 -c '
import json, re, sys
with open(sys.argv[2], encoding="utf-8") as f:
    expected = {fp.replace(":", "").lower() for entry in json.load(f) for fp in entry["target"]["sha256_cert_fingerprints"]}
actual = set(re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", sys.argv[1]))
if not actual or not actual <= expected:
    sys.exit("Сертификат APK не совпадает с отпечатком в web/landing/.well-known/assetlinks.json")
' "$CERTS" web/landing/.well-known/assetlinks.json
echo "Подпись проверена: сертификат совпадает с assetlinks.json"

OUT="build/publish"
rm -rf "$OUT"
mkdir -p "$OUT"
APK_NAME="moneta-$VERSION_NAME.apk"
cp "$APK" "$OUT/$APK_NAME"
cp "$APK" "$OUT/moneta.apk"
if command -v sha256sum > /dev/null; then
    SHA256="$(sha256sum "$APK" | cut -d ' ' -f 1)"
else
    SHA256="$(shasum -a 256 "$APK" | cut -d ' ' -f 1)"
fi
SIZE="$(wc -c < "$APK" | tr -d ' ')"

python3 -c '
import json, sys
code, name, apk, sha, size, date, changes_file, out, min_code = sys.argv[1:10]
with open(changes_file, encoding="utf-8") as f:
    changes = [line.strip() for line in f if line.strip()]
data = {"versionCode": int(code), "versionName": name, "apk": apk, "sha256": sha, "size": int(size), "date": date, "changes": changes, "minVersionCode": int(min_code)}
with open(out, "w", encoding="utf-8") as f:
    json.dump(data, f, ensure_ascii=False, indent=2)
    f.write("\n")
' "$VERSION_CODE" "$VERSION_NAME" "$APK_NAME" "$SHA256" "$SIZE" "$(date +%F)" "$CHANGES_FILE" "$OUT/android.json" "$MIN_VERSION_CODE"

echo "Подготовлено в $OUT: $APK_NAME, moneta.apk, android.json (versionCode $VERSION_CODE, minVersionCode $MIN_VERSION_CODE)"
if [[ "$DRY_RUN" == 1 ]]; then
    echo "--dry-run: загрузка пропущена"
    exit 0
fi

# Сначала APK, потом JSON. rsync пишет во временный файл и переименовывает его — подмена android.json атомарна.
rsync "$OUT/$APK_NAME" "$OUT/moneta.apk" "$MONETA_PUBLISH_SSH:$MONETA_PUBLISH_DIR/"
rsync "$OUT/android.json" "$MONETA_PUBLISH_SSH:$MONETA_PUBLISH_DIR/"

REMOTE_JSON="$(curl -fsS "$BASE_URL/updates/android.json")"
python3 -c '
import json, sys
remote = json.loads(sys.argv[1])
if remote.get("versionCode") != int(sys.argv[2]) or remote.get("sha256") != sys.argv[3]:
    sys.exit("android.json на сервере не совпадает с опубликованным")
' "$REMOTE_JSON" "$VERSION_CODE" "$SHA256"
curl -fsSI "$BASE_URL/updates/$APK_NAME" > /dev/null
echo "Опубликовано: versionCode $VERSION_CODE, versionName $VERSION_NAME"
