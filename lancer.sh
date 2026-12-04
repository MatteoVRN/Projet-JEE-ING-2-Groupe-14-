#!/usr/bin/env bash
# Lance tout le projet en une commande : construction, infrastructure,
# services et philosophes, puis affiche le diner en direct.
# Usage : ./lancer.sh                (menu)
#         ./lancer.sh 5              (partie directement : 1..6)
#         ./lancer.sh 5 3            (partie, nombre de philosophes)
#         REBUILD=1 ./lancer.sh      (force la reconstruction des jars)
# Arret : Ctrl+C
set -uo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
PROJET="$ROOT/projet"
LOGS="$PROJET/logs"
PART="${1:-}"
COUNT="${2:-5}"
PIDS=()
USE_DOCKER=0
TAIL_PID=""

jar() {
  case "$1" in
    eureka)      echo "$PROJET/eureka-server/target/eureka-server-0.0.1-SNAPSHOT.jar" ;;
    supervisor)  echo "$PROJET/supervisor-service/target/supervisor-service-0.0.1-SNAPSHOT.jar" ;;
    monitor)     echo "$PROJET/monitor-service/target/monitor-service-0.0.1-SNAPSHOT.jar" ;;
    philosopher) echo "$PROJET/philosopher-service/target/philosopher-service-0.0.1-SNAPSHOT.jar" ;;
  esac
}

step() { printf '\n\033[36m==> %s\033[0m\n' "$1"; }
fail() { printf '\n\033[31mERREUR : %s\033[0m\n' "$1"; exit 1; }

port_open() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }

wait_port() {
  printf '    attente de %s (port %s)...' "$2" "$1"
  for _ in $(seq 1 120); do
    if port_open "$1"; then printf ' \033[32mpret\033[0m\n'; return 0; fi
    sleep 1
  done
  printf ' \033[31mpas de reponse\033[0m\n'
  fail "$2 ne demarre pas : voir projet/logs/"
}

start_java() {
  local name="$1" jarfile="$2"; shift 2
  java -jar "$jarfile" "$@" > "$LOGS/$name.log" 2>&1 &
  PIDS+=($!)
  echo "    $name lance (logs : projet/logs/$name.log)"
}

cleanup() {
  trap - EXIT INT TERM
  step "Arret"
  [ -n "$TAIL_PID" ] && kill "$TAIL_PID" 2>/dev/null
  for pid in "${PIDS[@]}"; do kill "$pid" 2>/dev/null; done
  wait 2>/dev/null
  echo "    services Java arretes"
  if [ "$USE_DOCKER" = 1 ]; then (cd "$ROOT" && docker compose down); fi
  exit 0
}
trap cleanup EXIT INT TERM

# ------------------------------------------------------------------ choix
NAMES=("" \
  "Partie 1 - philosophes gates (aucune protection)" \
  "Partie 2 - superviseur naif (interblocage)" \
  "Partie 3.1 - demande atomique sans verrou" \
  "Partie 3.2 - section critique verrouillee" \
  "Partie 3.3 - protocole distribue par jetons" \
  "Partie 3.4 - ZooKeeper")
PROFILES=("" "" naive pair pair token zookeeper)
REGISTRIES=("" "" naive naive locked "" "")

if [ -z "$PART" ]; then
  printf '\n  \033[36mDiner des philosophes - que lancer ?\033[0m\n'
  for i in 1 2 3 4 5 6; do echo "   $i. ${NAMES[$i]}"; done
  echo
  read -rp "  Choix [1-6] : " PART
fi
case "$PART" in 1|2|3|4|5|6) ;; *) trap - EXIT; fail "choix invalide : $PART" ;; esac
PROFILE="${PROFILES[$PART]}"
REGISTRY="${REGISTRIES[$PART]}"
echo "  -> ${NAMES[$PART]}, $COUNT philosophes"

# ------------------------------------------------------------------ prerequis
step "Verifications"
command -v java >/dev/null || fail "Java introuvable : installer Java 21 ou plus"
echo "    Java present"
if command -v docker >/dev/null && docker info >/dev/null 2>&1; then
  USE_DOCKER=1
  echo "    Docker present : Kafka, moniteur, Grafana actives"
else
  echo "    Sans Docker (ou Docker arrete) : pas de Kafka ni de moniteur, evenements affiches ici"
fi
[ "$PROFILE" = zookeeper ] && [ "$USE_DOCKER" = 0 ] && fail "la partie ZooKeeper a besoin de Docker"
for p in 8060 8070 $(seq 8080 $((8080 + COUNT - 1))); do
  port_open "$p" && fail "port $p deja utilise : un ancien lancement tourne encore ?"
done

# ------------------------------------------------------------------ construction
NEED_BUILD="${REBUILD:-0}"
for n in eureka supervisor monitor philosopher; do [ -f "$(jar $n)" ] || NEED_BUILD=1; done
if [ "$NEED_BUILD" = 0 ]; then
  OLDEST="$(ls -t "$(jar eureka)" "$(jar supervisor)" "$(jar monitor)" "$(jar philosopher)" | tail -1)"
  NEWER="$(find "$PROJET" \( -name target -o -name logs \) -prune -o -type f \
    \( -name '*.java' -o -name '*.properties' -o -name pom.xml -o -name '*.html' \) -newer "$OLDEST" -print -quit)"
  [ -n "$NEWER" ] && NEED_BUILD=1
fi
if [ "$NEED_BUILD" != 0 ]; then
  step "Construction des jars (sans les tests, ~1 min ; tests : cd projet && ./mvnw verify)"
  (cd "$PROJET" && ./mvnw -q clean install -DskipTests) || fail "la construction a echoue"
  echo "    jars construits"
else
  step "Jars deja a jour (forcer : REBUILD=1 ./lancer.sh)"
fi
mkdir -p "$LOGS"
rm -f "$LOGS"/*.log

# ------------------------------------------------------------------ infrastructure
if [ "$USE_DOCKER" = 1 ]; then
  step "Infrastructure Docker (Kafka, Kafka UI, Eureka, ZooKeeper, Prometheus, Grafana)"
  (cd "$ROOT" && docker compose up -d) || fail "docker compose up a echoue"
  wait_port 9094 Kafka
  wait_port 8761 Eureka
  [ "$PROFILE" = zookeeper ] && wait_port 2181 ZooKeeper
else
  step "Eureka"
  if port_open 8761; then echo "    deja demarre"
  else start_java eureka "$(jar eureka)"; wait_port 8761 Eureka; fi
fi

# ------------------------------------------------------------------ services
if [ -n "$REGISTRY" ]; then
  step "Superviseur (registre $REGISTRY)"
  start_java supervisor "$(jar supervisor)" --supervisor.registry="$REGISTRY"
  wait_port 8060 superviseur
fi
if [ "$USE_DOCKER" = 1 ]; then
  step "Moniteur"
  start_java monitor "$(jar monitor)" --monitor.philosopher-count="$COUNT"
  wait_port 8070 moniteur
  sleep 3
  curl -fsS -X POST http://localhost:8070/reset >/dev/null && echo "    moniteur remis a zero"
fi

# ------------------------------------------------------------------ philosophes
step "Philosophes"
for ((id = 0; id < COUNT; id++)); do
  ARGS=(--philosopher.id="$id" --philosopher.count="$COUNT")
  [ -n "$PROFILE" ] && ARGS+=(--spring.profiles.active="$PROFILE")
  [ "$USE_DOCKER" = 0 ] && ARGS+=(--philosopher.events=log)
  start_java "philosopher-$id" "$(jar philosopher)" "${ARGS[@]}"
done

# ------------------------------------------------------------------ resume
step "C'est parti"
echo "    Eureka      http://localhost:8761"
if [ "$USE_DOCKER" = 1 ]; then
  echo "    Moniteur    http://localhost:8070   (violations, jetons, equite)"
  echo "    Kafka UI    http://localhost:8090"
  echo "    Grafana     http://localhost:3000   (admin / admin)"
  command -v xdg-open >/dev/null && xdg-open http://localhost:8070 >/dev/null 2>&1 &
fi
[ "$PART" = 1 ] && echo "    Attendu : des voisins mangent en meme temps (violations visibles sur le moniteur)."
[ "$PART" = 2 ] && echo "    Attendu : tot ou tard plus personne ne mange (interblocage), les lignes s'arretent."
printf '\n    \033[36mEvenements en direct (vert = mange, jaune = a faim). Ctrl+C pour tout arreter.\033[0m\n\n'

tail -q -n +1 -F "$LOGS"/philosopher-*.log 2>/dev/null \
  | grep --line-buffered -o '\[P[0-9]\+\].*' \
  | sed -u -e 's/.* EATING$/\x1b[32m&\x1b[0m/' -e 's/.* HUNGRY$/\x1b[33m&\x1b[0m/' -e 's/^/    /' &
TAIL_PID=$!
wait "$TAIL_PID"
