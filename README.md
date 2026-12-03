# Projet-JEE-ING-2-Groupe-14 : Dîner des philosophes en microservices

## Modules (`projet/`)

| Module | Rôle | Port |
|---|---|---|
| `common` | Classes partagées : `LamportClock`, `PhilosopherEvent`, `EventType` | – |
| `eureka-server` | Annuaire des services | 8761 |
| `philosopher-service` | Un philosophe : boucle penser / avoir faim / manger, publie ses événements sur Kafka | 8080 + id |
| `monitor-service` | Consomme les événements, reconstruit l'historique, détecte les violations | 8070 |

Infrastructure (`docker-compose.yml`) : Kafka en mode KRaft (`localhost:9094` depuis l'hôte), Kafka UI (http://localhost:8090), Eureka (8761).

Prérequis : Java 21 ou plus, Docker.

## Lancer la partie 1 (philosophes gâtés + moniteur)

### Windows (PowerShell)

```powershell
cd projet
.\mvnw clean install                          # compile et teste tous les modules
cd ..
docker compose up -d                          # Kafka, Kafka UI, Eureka
cd projet
java -jar monitor-service\target\monitor-service-0.0.1-SNAPSHOT.jar      # terminal 1
powershell -ExecutionPolicy Bypass -File .\start-philosophers.ps1      # terminal 2 : 5 fenêtres
```

### Linux / macOS

```bash
cd projet
./mvnw clean install
cd ..
docker compose up -d
cd projet
java -jar monitor-service/target/monitor-service-0.0.1-SNAPSHOT.jar &   # moniteur
./start-philosophers.sh                                                 # 5 philosophes, logs dans logs/
tail -f logs/philosopher-*.log
```

Arrêt : `kill $(cat logs/philosophers.pid)` (Linux) ou Ctrl+C dans chaque fenêtre (Windows), puis `docker compose down`.

## Ce qu'on doit voir

- http://localhost:8761 : 5 instances `PHILOSOPHER-SERVICE` et `MONITOR-SERVICE` (après ~30 s).
- http://localhost:8090 : le topic `philosopher-events` (3 partitions) et ses messages.
- http://localhost:8070 : l'état de chaque philosophe en direct, l'historique trié par (horloge, id) et les violations.
  En partie 1, des violations **doivent** apparaître : rien ne protège les fourchettes.

Endpoints JSON du moniteur : `GET /events`, `GET /state`, `GET /violations`.
