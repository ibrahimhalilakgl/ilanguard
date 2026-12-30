#!/usr/bin/env bash
#
# Docker imajını, canlı ortama gönderilmeden önce gerçek bir PostgreSQL ile ayağa kaldırır
# ve çalışan konteyneri doğrular. Konteyner, canlı ortamdaki gibi 512 MB bellekle sınırlanır.
#
#   scripts/imaj-testi.sh <imaj> <beklenen-commit>

set -euo pipefail

IMAGE="${1:?Kullanım: imaj-testi.sh <imaj> <beklenen-commit>}"
EXPECTED_COMMIT="${2:?Kullanım: imaj-testi.sh <imaj> <beklenen-commit>}"

SUFFIX="$$"
NETWORK="ilanguard-imaj-testi-$SUFFIX"
DATABASE="ilanguard-imaj-testi-db-$SUFFIX"
APP="ilanguard-imaj-testi-app-$SUFFIX"

# Başarılı da olsa başarısız da olsa arkada konteyner bırakma; başarısızsa önce logları göster.
cleanup() {
    status=$?
    if [ "$status" -ne 0 ]; then
        echo "--- Uygulama logları (son 200 satır) ---"
        docker logs --tail 200 "$APP" 2>&1 || true
    fi
    docker rm --force "$APP" "$DATABASE" >/dev/null 2>&1 || true
    docker network rm "$NETWORK" >/dev/null 2>&1 || true
}
trap cleanup EXIT

docker network create "$NETWORK" >/dev/null

echo "PostgreSQL başlatılıyor..."
docker run --detach --name "$DATABASE" --network "$NETWORK" \
    --env POSTGRES_DB=ilanguard --env POSTGRES_USER=ilanguard --env POSTGRES_PASSWORD=ilanguard \
    postgres:17-alpine >/dev/null

# TCP üzerinden sor: ilk kurulum sırasında sunucu yalnızca yerel sokette dinler, o an hazır sayılmamalı.
for _ in $(seq 1 60); do
    if docker exec "$DATABASE" pg_isready --host 127.0.0.1 --username ilanguard --dbname ilanguard >/dev/null 2>&1; then
        break
    fi
    sleep 1
done
docker exec "$DATABASE" pg_isready --host 127.0.0.1 --username ilanguard --dbname ilanguard >/dev/null

echo "Uygulama konteyneri başlatılıyor: $IMAGE"
docker run --detach --name "$APP" --network "$NETWORK" --memory 512m \
    --publish 127.0.0.1::8080 \
    --env DB_HOST="$DATABASE" --env DB_NAME=ilanguard --env DB_USER=ilanguard --env DB_PASSWORD=ilanguard \
    "$IMAGE" >/dev/null

PORT="$(docker port "$APP" 8080/tcp | head -n 1 | sed 's/.*://')"

bash "$(dirname "$0")/dogrula.sh" "http://127.0.0.1:$PORT" "$EXPECTED_COMMIT" 180

echo "Çalışan kullanıcı: $(docker exec "$APP" whoami)"
