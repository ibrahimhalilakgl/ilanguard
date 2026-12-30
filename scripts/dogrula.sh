#!/usr/bin/env bash
#
# Çalışan bir İlanGuard örneğini doğrular. Pipeline'ın Deploy aşamasında iki kez kullanılır:
# önce yeni Docker imajı yerel bir konteynerde, sonra deploy edilen canlı ortam üzerinde.
#
#   scripts/dogrula.sh <adres> <beklenen-commit> [zaman-aşımı-saniye]
#
# Doğrulananlar:
#   1. Sürüm    : /actuator/info, beklenen commit'i bildiriyor (eski sürüm hâlâ yayında değil)
#   2. Sağlık   : /actuator/health "UP" (veritabanı bağlantısı dahil)
#   3. Arayüz   : ana sayfa açılıyor
#   4. Veri     : REST API örnek referans fiyatları veritabanından okuyor (Flyway göçleri uygulanmış)
#
# Herhangi biri sağlanmazsa sıfırdan farklı kodla çıkar; pipeline aşaması başarısız olur.

set -euo pipefail

BASE_URL="${1:?Kullanım: dogrula.sh <adres> <beklenen-commit> [zaman-aşımı-saniye]}"
EXPECTED_COMMIT="${2:?Kullanım: dogrula.sh <adres> <beklenen-commit> [zaman-aşımı-saniye]}"
TIMEOUT="${3:-600}"
BASE_URL="${BASE_URL%/}"
EXPECTED_REFERENCE_PRICES=24

fail() {
    echo "::error title=Doğrulama başarısız::$1"
    exit 1
}

# Yanıt gövdesini yazar; bağlantı hatasında ya da 4xx/5xx durumunda başarısız olur.
fetch() {
    curl --silent --show-error --fail --max-time 30 "$1"
}

echo "Doğrulanan adres : $BASE_URL"
echo "Beklenen commit  : $EXPECTED_COMMIT"

# 1. Sürüm: yeni sürüm yayına girene kadar bekle. Deploy sürerken eski sürüm yanıt verir
#    ya da uygulama henüz açılmamıştır; ikisi de "henüz değil" demektir.
deadline=$((SECONDS + TIMEOUT))
while :; do
    info="$(curl --silent --max-time 30 "$BASE_URL/actuator/info" || true)"
    live_commit="$(printf '%s' "$info" | sed -n 's/.*"commit":"\([^"]*\)".*/\1/p')"
    if [ "$live_commit" = "$EXPECTED_COMMIT" ]; then
        break
    fi
    if [ "$SECONDS" -ge "$deadline" ]; then
        fail "$TIMEOUT saniye içinde beklenen sürüm yayına girmedi. Yayındaki commit: ${live_commit:-yanıt yok}"
    fi
    echo "  henüz değil (yayındaki commit: ${live_commit:-yanıt yok}), $((deadline - SECONDS)) sn kaldı"
    sleep 10
done
echo "✔ Sürüm   : beklenen commit yayında"

# 2. Sağlık
health="$(fetch "$BASE_URL/actuator/health")" || fail "Sağlık ucu yanıt vermedi"
case "$health" in
    *'"status":"UP"'*) echo "✔ Sağlık  : UP" ;;
    *) fail "Sağlık ucu UP dönmedi: $health" ;;
esac

# 3. Arayüz
home="$(fetch "$BASE_URL/")" || fail "Ana sayfa açılmadı"
case "$home" in
    *'id="app-title"'*) echo "✔ Arayüz  : ana sayfa açılıyor" ;;
    *) fail "Ana sayfa beklenen içeriği göstermiyor" ;;
esac

# 4. Veri
prices="$(fetch "$BASE_URL/api/reference-prices")" || fail "Referans fiyatlar okunamadı"
price_count="$(printf '%s' "$prices" | grep -o '"brand"' | wc -l | tr -d ' ')"
if [ "$price_count" -ne "$EXPECTED_REFERENCE_PRICES" ]; then
    fail "Referans fiyat sayısı $EXPECTED_REFERENCE_PRICES olmalıydı, $price_count bulundu"
fi
echo "✔ Veri    : $price_count referans fiyat veritabanından okundu"

echo "Doğrulama başarılı."
