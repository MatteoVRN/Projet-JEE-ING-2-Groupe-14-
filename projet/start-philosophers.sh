#!/usr/bin/env bash
# Lance N philosophes en arriere-plan (id 0 -> port 8080, id 1 -> 8081, ...).
# Les logs vont dans logs/philosopher-<id>.log.
# Prerequis : Eureka demarre sur localhost:8761 et le jar construit (./mvnw clean install)
# Usage : ./start-philosophers.sh              (5 philosophes, partie 1)
#         ./start-philosophers.sh 3
#         ./start-philosophers.sh 5 token      (naive, pair, token, zookeeper ; cumulable : token,json)
# Arret : kill $(cat logs/philosophers.pid)
set -euo pipefail

COUNT="${1:-5}"
PROFILE="${2:-}"
DIR="$(cd "$(dirname "$0")" && pwd)"
JAR="$DIR/philosopher-service/target/philosopher-service-0.0.1-SNAPSHOT.jar"

if [ ! -f "$JAR" ]; then
  echo "Jar introuvable : $JAR. Lance d'abord : ./mvnw clean install" >&2
  exit 1
fi

mkdir -p "$DIR/logs"
: > "$DIR/logs/philosophers.pid"
for ((id = 0; id < COUNT; id++)); do
  java -jar "$JAR" --philosopher.id="$id" --philosopher.count="$COUNT" \
    ${PROFILE:+--spring.profiles.active="$PROFILE"} \
    > "$DIR/logs/philosopher-$id.log" 2>&1 &
  echo $! >> "$DIR/logs/philosophers.pid"
  echo "P$id lance (port 808$id), logs : logs/philosopher-$id.log"
done
echo "Suivre les logs : tail -f logs/philosopher-*.log"
