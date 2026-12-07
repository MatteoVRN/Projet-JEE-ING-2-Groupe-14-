# Projet-JEE-ING-2-Groupe-14 : Dîner des philosophes en microservices

Le problème du dîner des philosophes résolu de plusieurs façons, chacune dans un microservice Spring Boot : avec un protocole distribué par jetons et avec ZooKeeper.

- Spécification du protocole à jetons : [docs/protocole.md](docs/protocole.md)
- Rapport (choix, tests, mesures, limites) : [docs/rapport.md](docs/rapport.md)

## Lancement rapide

- **Windows** : double-cliquer sur `lancer.bat`.
- **Linux / macOS** : `./lancer.sh`.

Un menu propose la version sans protection, puis les deux solutions sans point central :

| Choix | Partie | Profil | Ce qu'on observe |
|---|---|---|---|
| 1 | 1 — philosophes gâtés | *(aucun)* | des **violations** : rien ne protège les fourchettes |
| 2 | 3.3 — protocole distribué par jetons | `token` | aucune violation, aucun jeton dupliqué |
| 3 | 3.4 — ZooKeeper | `zookeeper` | aucune violation |

Le script fait ensuite tout le reste :
- il construit les jars si besoin ;
- il démarre l'infrastructure (Docker si disponible, sinon Eureka seul) ;
- il lance le moniteur, puis les philosophes ;
- il affiche les événements en direct.

Les parties 2 à 3.2 restent implémentées et testées, mais ne sont pas proposées par le script : on les lance à la main, comme décrit dans [Lancer chaque partie](#lancer-chaque-partie).

Entrée (Windows) ou Ctrl+C (Linux) arrête tout.

Sans Docker, Kafka et le moniteur sont désactivés : les événements restent visibles dans le terminal. La partie ZooKeeper, elle, ne peut pas se lancer sans Docker.

Options :
- `lancer.bat -Part 1 -Count 3 -Rebuild`
- `./lancer.sh 1 3`, ou `REBUILD=1 ./lancer.sh`

## Modules (`projet/`)

| Module | Rôle | Port |
|---|---|---|
| `common` | Classes partagées : `LamportClock`, `PhilosopherEvent`, `TokenEvent` | – |
| `eureka-server` | Annuaire des services | 8761 |
| `philosopher-service` | Un philosophe : boucle penser / avoir faim / manger, stratégie choisie par profil | 8080 + id |
| `supervisor-service` | Superviseur centralisé des fourchettes (parties 2, 3.1, 3.2) | 8060 |
| `monitor-service` | Consomme les événements Kafka, détecte les violations, suit les jetons, mesure l'équité | 8070 |

Infrastructure (`docker-compose.yml`) :

| Service | Adresse |
|---|---|
| Kafka (KRaft) | `localhost:9094` |
| Kafka UI | http://localhost:8090 |
| Eureka | http://localhost:8761 |
| ZooKeeper | `localhost:2181` |
| Prometheus | http://localhost:9090 |
| Grafana | http://localhost:3000 (admin / admin) |

Prérequis : Java 21 ou plus et Docker.

## Démarrage commun à toutes les parties

```bash
cd projet
./mvnw clean install          # compile et lance les ~240 tests (Windows : .\mvnw)
cd ..
docker compose up -d          # Kafka, Kafka UI, Eureka, ZooKeeper, Prometheus, Grafana
cd projet
java -jar monitor-service/target/monitor-service-0.0.1-SNAPSHOT.jar     # moniteur : http://localhost:8070
```

Avant de relancer les philosophes, remettre le moniteur à zéro (bouton sur la page, ou `POST /reset`) : les horloges et les numéros de séquence repartent de 0.

## Lancer chaque partie

Les philosophes se lancent avec le script, en passant le profil Spring de la partie :

```bash
./start-philosophers.sh 5 <profil>                                         # Linux / macOS
powershell -ExecutionPolicy Bypass -File .\start-philosophers.ps1 -Profile <profil>   # Windows
```

| Partie du sujet | Profil des philosophes | Superviseur | Ce qu'on observe sur le moniteur |
|---|---|---|---|
| 1. Philosophes gâtés | *(aucun)* | – | Des **violations** : rien ne protège les fourchettes. |
| 2. Superviseur naïf | `naive` | `supervisor.registry=naive` | Tôt ou tard un **interblocage** : chacun tient sa fourchette de gauche, plus personne ne mange. |
| 3.1 Demande atomique sans verrou | `pair` | `supervisor.registry=naive` | Plus d'interblocage, mais la course reste possible (voir les tests, elle est rare en vrai). |
| 3.2 Section critique verrouillée | `pair` | `supervisor.registry=locked` (ou `per-fork`) | Aucune violation. |
| 3.3 Protocole à jetons | `token` | – (aucun superviseur) | Aucune violation, aucun jeton dupliqué ; les jetons circulent (section « Jetons »). |
| 3.4 ZooKeeper | `zookeeper` | – | Aucune violation. |

Superviseur (parties 2 à 3.2) :

```bash
java -jar supervisor-service/target/supervisor-service-0.0.1-SNAPSHOT.jar --supervisor.registry=naive
```

Sans Docker ni Kafka, on peut lancer les philosophes avec `--philosopher.events=log` : les événements restent alors dans les logs.

Profil supplémentaire `json` (cumulable : `token,json`) : logs structurés, une ligne JSON par événement avec l'identifiant du philosophe et son horloge de Lamport.

## Supervision

- Chaque service expose `/actuator/prometheus` et `/actuator/health`.
- Grafana (http://localhost:3000) contient le tableau de bord **Dîner des philosophes** : repas par seconde, temps d'attente, qui mange, retransmissions, violations et jetons dupliqués. Arrêter un philosophe fait chuter le panneau « Philosophes en vie » et monter les retransmissions des autres.

## Kubernetes

```bash
kubectl apply -f k8s/
kubectl -n diner get pods                 # philosopher-0 ... philosopher-4, monitor, kafka
minikube service monitor -n diner         # ou http://<ip-du-noeud>:30070
```

Les images sont construites et publiées sur GitHub Container Registry par la CI (`.github/workflows/ci.yml`). Kubernetes 1.28 ou plus récent est nécessaire (le numéro du philosophe vient du label `apps.kubernetes.io/pod-index`).

## Tests

`./mvnw verify` lance tous les tests, sans Docker (Kafka et ZooKeeper sont embarqués dans les tests qui en ont besoin). Le détail et les résultats sont dans le [rapport](docs/rapport.md#5-tests-et-résultats).
