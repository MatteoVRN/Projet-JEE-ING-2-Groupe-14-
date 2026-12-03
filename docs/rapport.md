# Rapport : Dîner des philosophes en microservices

Groupe 14, ING 2. La partie 5 du sujet (Master–Worker) n'a pas été traitée.

## 1. Architecture

```mermaid
flowchart LR
    subgraph Philosophes
      P0[philosopher-service<br/>P0 :8080]
      P1[P1 :8081]
      P2[P2 :8082]
      P3[P3 :8083]
      P4[P4 :8084]
    end
    E[eureka-server :8761]
    S[supervisor-service :8060]
    K[(Kafka<br/>philosopher-events<br/>token-events)]
    M[monitor-service :8070]
    Z[(ZooKeeper :2181)]
    PR[Prometheus] --> G[Grafana]

    P0 & P1 & P2 & P3 & P4 -- s'enregistrent --> E
    P0 & P1 & P2 & P3 & P4 -- événements --> K --> M
    P0 & P1 & P2 & P3 & P4 -. profils naive / pair .-> S
    P0 <-. profil token : REQUEST / RELEASE / TOKEN .-> P1
    P0 & P1 & P2 & P3 & P4 -. profil zookeeper .-> Z
    PR -- /actuator/prometheus --> P0 & M
```

| Module | Rôle |
|---|---|
| `common` | Bibliothèque partagée : `LamportClock`, `PhilosopherEvent`, `TokenEvent`. Simple jar, sans `main` ni plugin Spring Boot. |
| `eureka-server` | Annuaire des services. |
| `philosopher-service` | Un philosophe = un processus. La boucle est toujours la même ; seule la `ForkStrategy` change, choisie par profil Spring. |
| `supervisor-service` | Superviseur centralisé des parties 2 à 3.2. Trois registres au choix : `naive`, `locked`, `per-fork`. |
| `monitor-service` | Consomme les événements Kafka. Reconstruit l'historique, détecte les violations, suit les jetons, mesure l'équité. Sert d'**oracle** à toutes les parties. |

**Le choix central : le patron Stratégie.** Le cycle d'un philosophe (penser, avoir faim, `acquire()`, manger, `release()`) ne change jamais. Chaque partie du sujet n'est qu'une implémentation de `ForkStrategy { acquire(); release(); }` :

| Profil | Stratégie | Partie |
|---|---|---|
| *(aucun)* | `NoForkStrategy` | 1 |
| `naive` | `NaiveSupervisorStrategy` | 2 |
| `pair` | `PairSupervisorStrategy` | 3.1 et 3.2 |
| `token` | `TokenManager` | 3.3 |
| `zookeeper` | `ZookeeperStrategy` | 3.4 |

Comparer les solutions revient ainsi à changer un seul paramètre, sans toucher au reste.

## 2. Partie 1 : socle et philosophes gâtés

| Choix | Alternative écartée | Pourquoi |
|---|---|---|
| Boucle dans un **thread dédié**, lancé par un `ApplicationRunner` | Boucler dans `run()`, `@Scheduled`, un thread Tomcat | `run()` s'exécute sur `main` : y boucler bloquerait la fin du démarrage. `@Scheduled` sert aux tâches courtes et périodiques. Les threads Tomcat servent aux requêtes HTTP (très sollicités en 3.3). |
| **Arrêt propre** : `@PreDestroy` interrompt le thread, `release()` dans un `finally` | Laisser la JVM tuer le thread | Un philosophe arrêté pendant un repas rend ses fourchettes. |
| `LamportClock` sur un **`AtomicLong`** (`incrementAndGet`, `updateAndGet`) | `synchronized` | Une seule opération atomique par appel, sans verrou. Testé avec 8 threads × 10 000 opérations : aucun incrément perdu. |
| Kafka avec **deux listeners** (`kafka:9092` pour les conteneurs, `localhost:9094` pour l'hôte) | Un seul listener | L'adresse annoncée aux clients doit être résolvable par eux : c'est la première source de bugs avec Kafka sous Docker. |
| Clé Kafka = **`philosopherId`** | Pas de clé | Tous les événements d'un philosophe vont dans la même partition, donc restent **ordonnés entre eux**. |

### Deux corrections du moniteur

Le moniteur détecte les violations, c'est-à-dire deux voisins qui mangent en même temps. Dans sa première version, il comparait l'état courant des voisins **dans l'ordre d'arrivée des messages**. Cette version produisait deux sortes de fausses violations :

1. **DONE était publié après `release()`.** Un voisin pouvait prendre la fourchette et publier EATING avant notre DONE. Correction : DONE est publié **juste avant** `release()`. La période `[EATING, DONE]` est alors toujours incluse dans la période où les fourchettes sont réellement détenues.
2. **Kafka n'ordonne qu'à l'intérieur d'une partition.** Avec 3 partitions, le DONE de P1 peut arriver après l'EATING de P2, même s'il a eu lieu avant. Correction : le moniteur reconstruit les **périodes de repas** à partir des heures contenues dans les événements, et signale deux voisins dont les périodes **se chevauchent**.

**À discuter : horloges et heures.** En partie 1, les philosophes ne communiquent pas, donc leurs horloges de Lamport sont **indépendantes**. Trier par `(clock, id)` n'a un sens causal qu'entre événements d'un **même** philosophe ; entre deux philosophes, l'ordre obtenu est arbitraire. Ce n'est plus vrai en 3.3, où les messages relient les horloges (`h = max(h, reçu) + 1`). C'est pour cela que la détection des violations utilise l'heure réelle. Elle est fiable sur une seule machine (une seule horloge système), mais ne le serait plus avec des philosophes répartis sur plusieurs machines non synchronisées.

## 3. Parties 2, 3.1 et 3.2 : le superviseur

### 3.1 Superviseur naïf (partie 2)

`NaiveForkRegistry` est un tableau `owner[]`, **sans aucune synchronisation**. `NaiveSupervisorStrategy` suit le sujet à la lettre : GET (« libre ? »), POST (« je la prends ») pour la fourchette de gauche, puis pareil pour la droite. En cas de refus, elle attend et réessaie **en gardant** la fourchette déjà obtenue.

Chaque faille est reproduite par un test :

| Faille | Test | Résultat |
|---|---|---|
| **Interblocage** : chacun tient sa gauche et attend sa droite | `SupervisorStrategiesTest.strategieNaiveInterblocageQuandTousPrennentLeurGauche` | Personne ne mange ; F*i* est détenue par P*i* pour tout *i*. Reproduit aussi en conditions réelles (5 processus) : `owner` = 0, 1, 2, 3, 4 et le nombre de repas reste bloqué à 33. |
| **Course entre GET et POST** | `NaiveFlawsTest.courseEntreLeGetEtLePostDonneLaMemeFourchetteADeux` | Les deux philosophes obtiennent F2. |
| **Libérer la fourchette d'un autre** | `NaiveFlawsTest.unPhilosophePeutLibererLaFourchetteDUnAutre` | P3 libère F3, tenue par P2, la reprend, et ils mangent tous les deux avec. |
| **Point unique de défaillance** | `SupervisorStrategiesTest.superviseurEnPannePlusPersonneNeMange` | Superviseur injoignable : le philosophe réessaie indéfiniment et ne mange plus. |

Pour rendre l'interblocage reproductible, une pause (`pause-between-forks`) est ajoutée entre la prise des deux fourchettes. Pour la course, c'est une pause (`race-window`) entre la vérification et la réservation. **Ces pauses élargissent artificiellement la fenêtre** : sans elles, les failles existent toujours, mais se manifestent rarement.

### 3.2 Demande atomique sans verrou (partie 3.1)

`POST /forks/acquire-pair` vérifie F*i* et F*i*+1, puis réserve les deux, toujours sans synchronisation. L'interblocage disparaît, puisqu'on n'attend plus jamais avec une seule fourchette en main. Mais la course demeure.

**Test de concurrence** (`AcquirePairConcurrencyTest`) :
- les 5 philosophes sont bloqués sur un `CountDownLatch(1)`, libérés ensemble, et demandent leur paire ;
- on compte les fourchettes attribuées deux fois ;
- le test est répété des centaines de fois, avec une fenêtre de course de 1 ms.

### 3.3 Section critique verrouillée (partie 3.2)

On relance **exactement le même test** avec un verrou.

| Registre | Fourchettes attribuées deux fois |
|---|---|
| `naive` (appel direct) | **1 000** sur 200 itérations : avec la fenêtre de 1 ms, les 5 obtiennent leur paire à chaque fois |
| `naive` (à travers HTTP et Tomcat, `HttpConcurrencyTest`) | **231** sur 50 itérations |
| `locked` : un `ReentrantLock(true)` global | **0** sur 500 itérations (0 sur 100 à travers HTTP) |
| `per-fork` : un verrou par fourchette, pris dans l'ordre croissant | **0** sur 500 itérations |

Points de discussion :
- **Granularité.** Le verrou global sérialise même des philosophes sans fourchette commune (P0 et P2). Le verrou par fourchette laisse les non-voisins avancer en parallèle. Il faut alors prendre les deux verrous **dans un ordre global** (indice croissant) : sinon, deux threads du superviseur pourraient s'interbloquer entre eux, comme les philosophes naïfs. P4 prend donc F0 avant F4.
- **Équité.** `ReentrantLock(true)` sert les threads dans leur ordre d'arrivée ; sans `fair = true`, un thread peut être doublé indéfiniment. L'équité coûte un peu de débit.
- **Limite.** Le verrou n'existe que **dans une JVM**. Deux superviseurs (pour la tolérance aux pannes) ne se coordonneraient pas, et le superviseur reste un point unique de défaillance. C'est ce qui motive les parties 3.3 et 3.4.

## 4. Partie 3.3 : protocole distribué par jetons

La spécification complète, avec les scénarios déroulés et leurs diagrammes de séquence, est dans **[protocole.md](protocole.md)**. En résumé :
- il y a un jeton par fourchette ;
- une demande est horodatée par Lamport et diffusée à tous ;
- un détenteur qui ne mange pas cède chaque jeton à **la demande la plus prioritaire `(ts, id)` qui en a besoin** ;
- on mange quand on détient ses deux jetons.

### Choix d'implémentation

| Choix | Pourquoi |
|---|---|
| Tout l'état du philosophe sous **un seul verrou** ; envois réseau **après** l'avoir relâché | C'est la section critique de la partie 3.2, transposée dans chaque philosophe. Ne jamais appeler le réseau en tenant le verrou évite que deux philosophes qui s'écrivent en même temps s'interbloquent. |
| Envois **asynchrones** sur des threads virtuels | La boucle et les threads Tomcat ne sont jamais bloqués par le réseau ; une diffusion part en parallèle vers tous les pairs. |
| **Retransmission** maison (délai exponentiel de 50 ms à 2 s, ±20 %), plutôt que `@Retry` de Resilience4j | Il faut un comportement différent par type de message : sans limite pour un jeton, limité pour une demande. Il faut aussi un rappel à la confirmation (pour sortir le jeton de l'état « en transit ») et un compteur exposé en métrique. Une boucle de 30 lignes, testée, était plus claire qu'une configuration de bibliothèque pour ce besoin. |
| `reqId` (UUID) et `seq` par jeton | Rendent tous les messages **idempotents**, donc retransmissibles sans danger. |
| Pairs trouvés par **Eureka** (id dans les métadonnées de l'instance) ou par une **liste fixe** | Liste fixe pour les tests et Kubernetes ; Eureka en développement. |

### Un défaut trouvé par les tests : jetons qui tournent en boucle

Le test de partition temporaire (P2 isolé 1 s) a d'abord échoué. Pendant la coupure, les RELEASE de P2 étaient abandonnés après leurs essais. Ses voisins gardaient donc en file une demande **déjà terminée**, qui était aussi la plus ancienne : ils envoyaient leurs jetons à P2, qui les renvoyait, et ainsi de suite indéfiniment (*livelock*).

**Correction (auto-réparation) :** un jeton transporte la demande pour laquelle il est cédé (`forReqId`). Si le destinataire l'a déjà terminée, il renvoie RELEASE à l'émetteur, ce qui purge la demande périmée. Après correction, le test passe.

### Interblocage, famine, équité (4.5)

- **Interblocage :** la demande la plus prioritaire du système obtient toujours ses jetons, et l'ordre `(ts, id)` étant total, une attente ne peut pas boucler (argument détaillé dans [protocole.md § 7](protocole.md#7-propriétés-et-arguments)).
- **Famine :** après avoir reçu une demande R, un philosophe n'émet plus que des demandes d'horodatage plus grand. Chacun peut donc doubler R au plus une fois.
- **Équité mesurée** (`EquityMeasurementTest`) : 5 philosophes affamés en permanence, repas de 5 ms, pendant 5 s.

| Philosophe | Repas | Attente moyenne | Attente max |
|---|---|---|---|
| P0 | 162 | 24,3 ms | 30,1 ms |
| P1 | 162 | 24,3 ms | 31,0 ms |
| P2 | 162 | 24,4 ms | 31,0 ms |
| P3 | 161 | 24,6 ms | 31,0 ms |
| P4 | 162 | 24,5 ms | 30,0 ms |

Indice de Jain : **1,0000** (équité parfaite). Coût : **10,3 messages par repas**, soit 4 REQUEST, 4 RELEASE (une diffusion de chaque aux N−1 autres) et 2,2 TOKEN.

**Trace « les 5 ont faim au même instant »** (`traceQuandLesCinqOntFaimAuMemeInstant`) :

```
   0,0 ms  P2  HUNGRY  horloge=2        113,5 ms  P0  EATING  horloge=11
   0,0 ms  P1  HUNGRY  horloge=2        144,5 ms  P0  DONE    horloge=12
   1,0 ms  P3  HUNGRY  horloge=2        155,5 ms  P1  EATING  horloge=29
   1,0 ms  P4  HUNGRY  horloge=2        189,5 ms  P2  EATING  horloge=36
   1,0 ms  P0  HUNGRY  horloge=2        222,5 ms  P3  EATING  horloge=44
                                        255,5 ms  P4  EATING  horloge=52
```

Les 5 demandes ont la même horloge. Les identifiants départagent : P0, puis P1, P2, P3, P4. Les philosophes mangent dans cet ordre, **un par un**. Les horloges, désormais liées par les messages, croissent le long de cette chaîne causale.

**Limite mise en évidence : l'effet de convoi.** Deux non-voisins (P0 et P2) pourraient manger en même temps, mais l'ordre total les sert un par un :
1. P2 cède F2 à P1, plus prioritaire, alors que P1 ne peut pas encore manger : F1 est chez P0.
2. P3 cède F3 à P2, qui attend F2… et ainsi de suite le long de la table.

Sur les 5 s, on mesure environ 0,8 mangeur à la fois, au lieu de 2 au maximum. **C'est le prix de l'équité stricte** : Chandy-Misra (fourchettes sales et propres) aurait permis plus de parallélisme, en contrepartie d'une règle de priorité plus difficile à expliquer. Une optimisation possible serait de ne pas diffuser la demande quand on détient déjà ses deux jetons ; nous ne l'avons pas implémentée, faute de temps pour la tester.

### Suivi des jetons par le moniteur (4.3)

Chaque transfert publie `TOKEN SENT` (émetteur) et `TOKEN RECEIVED` (destinataire) sur le topic `token-events`, avec la fourchette comme clé. Ces deux événements viennent de deux producteurs différents : leur ordre d'arrivée n'est pas garanti. Le moniteur s'appuie donc sur les **numéros de séquence** :
- le détenteur d'un jeton est celui qui a reçu le plus grand numéro ;
- deux réceptions du même numéro signalent un doublon.

`GET /tokens` affiche à tout instant les N jetons, chacun chez un seul philosophe ou en transit.

## 5. Tests et résultats

`./mvnw verify` lance **240 tests en environ 2 min 30**, sans Docker : Kafka et ZooKeeper sont embarqués dans les tests qui en ont besoin.

| Niveau | Classes de test | Nombre |
|---|---|---|
| Unitaires (JUnit 5 + Mockito) | `LamportClockTest`, `RequestQueueTest`, `TokenManagerTest` (Mockito remplace `PeerClient` : `verify(peers).sendToken(eq(1), …)`), `ForkRegistryTest`, `EventStoreTest`, `TokenTrackerTest`, `PhilosopherLoopTest` | 77 |
| Intégration | `ForkControllerTest` (`@WebMvcTest`), `HttpSupervisorClientTest` (vrai serveur HTTP), `EventConsumerTest` (Kafka embarqué), `TokenHttpIntegrationTest` (3 contextes Spring sur 3 ports, en HTTP, Eureka remplacé par une liste fixe), `ZookeeperProfileTest` (2 contextes Spring et un vrai ZooKeeper) | 11 |
| Concurrence | `AcquirePairConcurrencyTest`, `HttpConcurrencyTest`, `NaiveFlawsTest`, `SupervisorStrategiesTest`, `TokenProtocolConcurrencyTest` (`@RepeatedTest(100)` + `@RepeatedTest(20)`), deux tests de `ZookeeperStrategyTest` | 135 |
| Résilience | `TokenProtocolResilienceTest`, et le test de panne de `ZookeeperStrategyTest` | 14 |
| Mesures | `EquityMeasurementTest`, et le test de mesures de `ZookeeperStrategyTest` | 3 |

Pour les tests de concurrence et de résilience du protocole, les philosophes communiquent par un **réseau simulé en mémoire** (`InMemoryNetwork`). Il permet d'injecter des délais, des pertes, des réponses perdues (le message arrive, mais l'émetteur ne le sait pas), des doublons et la panne d'un philosophe. On peut ainsi répéter le test des centaines de fois en quelques secondes. Le vrai transport HTTP est testé à part (`TokenHttpIntegrationTest`).

**Oracles** :
- « jamais deux voisins en EATING en même temps » : chevauchement des périodes `[EATING, DONE]` ;
- « exactement N jetons, chacun chez un seul philosophe » : vérifié à l'arrêt ;
- « aucun (fourchette, seq) reçu deux fois » : vérifié sur les événements.

### Tableau des propriétés (5.5)

| Propriété | Solution | Testée ? | Comment | Résultat | Limites |
|---|---|---|---|---|---|
| Exclusion mutuelle | Jetons | Oui | 121 exécutions concurrentes (100 sans délai réseau, 20 avec, 1 à N = 2), dont 7 994 repas sur les 100 premières, + 10 exécutions avec 20 % de pertes et 20 % de doublons + intégration HTTP + 301 repas réels en 5 processus | 0 violation | **Vérifiée empiriquement**, pas prouvée. |
| Exclusion mutuelle | Superviseur `locked` / `per-fork` | Oui | 500 itérations concurrentes (100 via HTTP) | 0 violation | Une seule JVM. |
| Exclusion mutuelle | Superviseur `naive` | Oui | Mêmes tests | Violée (1 000 / 200) | Attendu. |
| Unicité des jetons | Jetons | Oui | Oracle `seq` + comptage à l'arrêt, sous pertes et doublons | 0 doublon | Idem. |
| Absence d'interblocage | Jetons, ZooKeeper (ordre croissant), `pair` | Partiellement | Chaque exécution doit atteindre un nombre de repas, sinon échec au délai | **Non observé** | La **prouver** demanderait une vérification formelle (modèle TLA+ ou model checking). Les tests ne couvrent que les entrelacements rencontrés. |
| Interblocage | `naive`, ZooKeeper sans ordre | Oui | Pause entre les deux fourchettes | Reproduit | – |
| Absence de famine | Jetons | Partiellement | Argument de Lamport + attente max mesurée (31 ms) | Non observée | Suppose tous les philosophes vivants. |
| Équité | Jetons / ZooKeeper | Oui (mesure) | Repas et attentes par philosophe | Jain 1,00 / 0,94 | Mesure sur une machine. |
| Tolérance aux délais, pertes, doublons | Jetons | Oui | `InMemoryNetwork` | Correct, retransmissions déclenchées | Délais simulés en mémoire, pas un vrai réseau. |
| Indisponibilité temporaire | Jetons | Oui | P2 isolé 1 s | Tout le monde remange ensuite | – |
| Panne définitive d'un philosophe | Jetons | Oui | P2 mort pendant qu'il a faim | **Ses voisins sont affamés**, aucune violation | Limite assumée : sûreté avant vivacité. |
| Panne définitive d'un philosophe | ZooKeeper | Oui | Expiration de session | Verrous libérés, le voisin mange | – |

## 6. Partie 3.4 : ZooKeeper, comparaison

`ZookeeperStrategy` utilise un `InterProcessMutex` (recette Curator) par fourchette, sur `/forks/i`, et un `InterProcessMultiLock` pour prendre les deux.

**Piège rencontré :** `InterProcessMultiLock` prend ses verrous **dans l'ordre de la liste**, en gardant le premier. Avec l'ordre (gauche, droite), on retrouve l'interblocage du superviseur naïf, et le test `sansOrdreGlobalLesVerrousZookeeperInterbloquentAussi` le montre. Les chemins sont donc triés par numéro croissant. ZooKeeper ne dispense pas de réfléchir à l'interblocage.

Mesures dans les mêmes conditions (5 affamés en permanence, repas de 5 ms, 5 s, une machine) :

| Critère | Protocole à jetons | ZooKeeper |
|---|---|---|
| Repas en 5 s | 809 | 806 |
| Attente moyenne | 24,3 à 24,6 ms (tous égaux) | 13,9 à 35,2 ms (P0 et P4 défavorisés) |
| Attente maximale | 31 ms | 132 ms |
| Équité (indice de Jain) | **1,0000** | 0,9357 |
| Messages par repas | **mesuré : 10,3** (2(N−1) diffusions + ~2 jetons), et il croît avec N | **estimé : 6 à 8 requêtes** au serveur ZooKeeper (par verrou : création d'un nœud séquentiel, lecture des enfants, éventuelle surveillance du prédécesseur, suppression), indépendant de N |
| Philosophe mort | **Ses voisins sont affamés** : ses jetons sont perdus | **Verrous libérés automatiquement** : ses nœuds éphémères disparaissent à l'expiration de sa session |
| Complexité du code (hors commentaires) | ~740 lignes (gestion des jetons, retransmissions, doublons, auto-réparation) et une spécification | ~70 lignes |
| Dépendance à un service central | **Aucune** | ZooKeeper, qu'il faut **répliquer** en production (ensemble de 3 ou 5 nœuds) |

**Remarques :**
- L'iniquité de ZooKeeper s'explique par l'ordre croissant : P0 (F0 puis F1) et P4 (F0 puis F4) se disputent F0 en premier.
- Les messages ZooKeeper sont une **estimation** tirée du fonctionnement de la recette Curator, pas une mesure.

**Conclusion.** Notre protocole est équitable et n'a aucun point central, mais il coûte plus de messages et ne survit pas à la mort d'un philosophe. ZooKeeper est plus simple et tolère les pannes de philosophes, mais il dépend d'un service central à répliquer. En production, on choisirait ZooKeeper (ou etcd) : un outil éprouvé, dont la tolérance aux pannes repose sur un consensus (ZAB) que nous n'avons pas à réécrire.

## 7. Partie 6 : DevOps

| Tâche | Réalisation | Choix et justification |
|---|---|---|
| 6.2 Conteneurs | `projet/Dockerfile` multi-étapes, un seul fichier pour tous les modules (`--build-arg MODULE=…`) | Étape JDK + Maven pour compiler, étape JRE seule pour exécuter ; utilisateur non root ; tas proportionnel à la limite mémoire. |
| 6.2 CI | `.github/workflows/ci.yml` : `./mvnw verify`, construction des 4 images, validation des manifestes Kubernetes (kubeconform) | Les images sont **construites à chaque push** et **publiées sur GHCR depuis `main`**. |
| 6.2 CD | Validation des manifestes au lieu d'un déploiement automatique | Déployer depuis GitHub vers un cluster local exigerait d'exposer le cluster. Le déploiement reste un `kubectl apply -f k8s/`. |
| 6.3 Kubernetes | `k8s/` : StatefulSet + Service headless pour les philosophes, Deployment pour le moniteur, Kafka en un seul broker, sondes `/actuator/health/readiness` et `/liveness` | **Eureka abandonné dans le cluster.** Le StatefulSet donne des noms DNS stables (`philosopher-0.philosopher`…), exactement l'annuaire dont le protocole a besoin : un composant de moins, et plus de délai de cache Eureka (30 s). L'identifiant vient du label `apps.kubernetes.io/pod-index`. |
| 6.4 Supervision | Micrometer + `/actuator/prometheus`. Métriques : `philosopher_meals_total`, `philosopher_wait_seconds` (histogramme), `philosopher_eating`, `philosopher_token_retries_total`, `philosopher_token_held`, `monitor_violations`, `monitor_token_duplicates`. Prometheus et Grafana dans le docker-compose, avec un tableau de bord préconfiguré. | Le panneau « Philosophes en vie » chute quand on arrête un philosophe ; les retransmissions des autres montent. |
| 6.4 Logs | Profil `json` : `logging.structured.format.console=ecs` ; l'id du philosophe et l'horloge de Lamport sont dans le MDC, donc présents dans chaque ligne | Vérifié : `"message":"[P3] t=3 EATING","philosopher":"3","clock":"3"`. |

## 8. Limites et ce qui n'a pas été vérifié

- **Non exécuté faute de Docker sur la machine de développement :**
  - le `docker-compose.yml` complet (Kafka, Kafka UI, ZooKeeper, Prometheus, Grafana) ;
  - le `Dockerfile` ;
  - le workflow GitHub Actions ;
  - les manifestes Kubernetes.

  Les chaînes Kafka et ZooKeeper sont en revanche testées avec des serveurs embarqués, et les métriques et logs JSON ont été vérifiés sur un philosophe réel.
- **Exclusion mutuelle et unicité des jetons : vérifiées empiriquement**, sur des milliers de repas et des centaines d'entrelacements, **pas prouvées**. L'absence d'interblocage est seulement « non observée ». Une preuve demanderait un modèle formel (TLA+).
- **Mort d'un philosophe dans le protocole à jetons :** détectée (logs « affamé depuis… ; pairs injoignables »), mais pas réparée. Régénérer un jeton sans détecteur de panne fiable risquerait un doublon.
- **Effet de convoi** quand tous ont faim en permanence : débit inférieur au maximum théorique.
- **Heures réelles** pour détecter les violations : fiables sur une machine, approximatives sur plusieurs.
- **État du moniteur en mémoire :** il est perdu au redémarrage et doit être remis à zéro quand on relance les philosophes.
