# Protocole distribué par jetons (partie 3.3)

Ce document spécifie le protocole utilisé par le profil `token` de `philosopher-service`.
Le code correspondant est dans [`projet/philosopher-service/src/main/java/projet/philosopher/token/`](../projet/philosopher-service/src/main/java/projet/philosopher/token/), principalement [`TokenManager.java`](../projet/philosopher-service/src/main/java/projet/philosopher/token/TokenManager.java).

Il n'y a **aucun superviseur** : les philosophes se coordonnent uniquement par messages HTTP entre eux.

## 1. Inspiration

Le protocole est un hybride de deux algorithmes classiques :

| Emprunt | Algorithme d'origine | Ce qu'on en garde |
|---|---|---|
| Des **jetons** qui circulent, un par fourchette | Chandy-Misra | Détenir le jeton = avoir le droit d'utiliser la fourchette. Un jeton ne se crée ni ne se détruit, il se transmet. |
| Une **priorité par horodatage** diffusée à tous | Ricart-Agrawala | Chaque demande porte une horloge de Lamport ; la plus ancienne passe en premier. |

On n'a pas repris les fourchettes « sales / propres » de Chandy-Misra : la priorité est donnée par l'horodatage, ce qui rend la règle de transfert plus simple à expliquer et à vérifier.

## 2. Règle d'attribution des fourchettes

Le sujet demande de définir quelles fourchettes un demandeur obtient, « sans contrainte de voisinage » pour les échanges. Notre règle :

- Il y a **N fourchettes et N jetons**. Le philosophe `i` mange avec les fourchettes `i` (gauche) et `(i+1) mod N` (droite).
- **Au départ**, le philosophe `i` détient le jeton de sa fourchette de gauche `i`.
- Un philosophe **mange quand il détient les jetons de ses deux fourchettes**.
- Les messages ne sont **pas limités aux voisins** : une demande est diffusée à **tous** les philosophes, et un jeton peut transiter par n'importe quel philosophe (par exemple un jeton cédé pour une demande déjà terminée est réacheminé par son destinataire).

## 3. Messages

Tous les messages sont des `POST` HTTP en JSON. Une réponse **200** signifie « message pris en compte ».

| Message | Route | Contenu | Envoyé à |
|---|---|---|---|
| `REQUEST` | `/peer/request` | `from`, `ts` (horloge de Lamport), `reqId` (UUID) | tous les autres philosophes |
| `RELEASE` | `/peer/release` | `from`, `ts`, `reqId` de la demande terminée | tous les autres philosophes |
| `TOKEN` | `/peer/token` | `fork`, `from`, `to`, `seq`, `ts`, `forReqId` | le seul destinataire |

- `reqId` identifie une demande de façon unique : il sert à **ignorer les doublons** dus aux retransmissions.
- `seq` est le **numéro de séquence du jeton**, incrémenté à chaque transfert : il sert à ignorer un jeton déjà reçu.
- `forReqId` est la demande pour laquelle le jeton est cédé (voir § 7.3).
- Chaque réception met à jour l'horloge de Lamport : `h = max(h, ts) + 1`.

## 4. Priorité

Chaque philosophe range les demandes qu'il connaît dans une file triée par **`(ts, id)`** : la plus petite horloge passe en premier, et à égalité d'horloge le plus petit identifiant.

C'est un **ordre total** : deux demandes différentes ne sont jamais ex æquo, et tous les philosophes les classent de la même façon (même s'ils n'en connaissent pas toujours le même ensemble).

## 5. Règles

Tout l'état d'un philosophe (jetons détenus, file des demandes, demande en cours) est protégé par **un seul verrou**. Chaque décision est prise sous ce verrou ; les envois réseau partent **après** l'avoir relâché, pour qu'aucun philosophe n'attende jamais le réseau en tenant son verrou.

**R1. Avoir faim.** Le philosophe crée sa demande `(ts = tick(), id, reqId)`, l'ajoute à sa propre file et diffuse `REQUEST` à tous. Il attend de détenir ses deux jetons. Tant qu'il attend, il **rediffuse** sa demande toutes les 2 s (même `reqId`, donc sans effet chez ceux qui l'ont déjà).

**R2. Règle de transfert** (appliquée après chaque événement : demande reçue, jeton reçu, fin de repas).
- S'il **mange**, il garde tous ses jetons ; les demandes reçues attendent dans la file.
- Sinon, pour chaque jeton détenu, il cherche **la demande la plus prioritaire qui a besoin de cette fourchette** :
  - si c'est la sienne, ou s'il n'y en a aucune, il **garde** le jeton ;
  - sinon il le **cède** au demandeur.

**R3. Manger.** Dès qu'il détient ses deux jetons, il mange. C'est correct car R2 garantit l'invariant : *hors repas, chaque jeton détenu va à la demande la plus prioritaire qui en a besoin*. Détenir les deux, c'est donc être prioritaire pour les deux.

**R4. Fin du repas.** Il retire sa demande, diffuse `RELEASE(reqId)` à tous, puis applique R2 : les jetons demandés partent, les autres restent chez lui (ils ne bougent que si quelqu'un en a besoin).

**R5. Transfert sûr.** Céder un jeton = le retirer des jetons détenus, incrémenter `seq`, le marquer **« en transit »**, puis l'envoyer. L'émetteur ne l'oublie qu'après la réponse 200. Le destinataire ignore un jeton dont il a déjà vu le numéro de séquence.

## 6. Scénarios déroulés

### 6.1 Deux demandes simultanées pour la même fourchette

P1 (fourchettes 1 et 2) et P2 (fourchettes 2 et 3) ont faim au même moment, avec la même horloge `ts = 3`. Au départ, P1 détient F1, P2 détient F2, P3 détient F3.

À horloge égale, **P1 passe avant P2** (plus petit identifiant).

```mermaid
sequenceDiagram
    participant P1 as P1 (détient F1)
    participant P2 as P2 (détient F2)
    participant P3 as P3 (détient F3, pense)
    P1->>P2: REQUEST(1, ts=3)
    P2->>P1: REQUEST(2, ts=3)
    P2->>P3: REQUEST(2, ts=3)
    Note over P2: F2 : demande la plus prioritaire = (3,1) P1<br/>(3,1) < (3,2) : P2 cède F2
    P2->>P1: TOKEN(F2, seq=1)
    Note over P1: F1 : sa propre demande est la meilleure, il garde<br/>détient F1 + F2 : il MANGE
    Note over P3: F3 : seul P2 la demande, P3 pense : il cède
    P3->>P2: TOKEN(F3, seq=1)
    Note over P2: détient F3, attend F2
    Note over P1: fin du repas
    P1->>P2: RELEASE(reqId de P1)
    Note over P1: F2 : meilleure demande = P2, il cède<br/>F1 : personne n'en a besoin, il garde
    P1->>P2: TOKEN(F2, seq=2)
    Note over P2: détient F2 + F3 : il MANGE
```

Les deux ne mangent jamais en même temps : il n'existe qu'**un** jeton F2.

### 6.2 Trois philosophes en cycle d'attente

Avec N = 3, chacun a besoin d'une fourchette tenue par son voisin : P0 veut F0 et F1, P1 veut F1 et F2, P2 veut F2 et F0. Les trois ont faim avec `ts = 5`. C'est exactement la situation qui interbloque la stratégie naïve (chacun tient sa gauche et attend sa droite).

Ordre total : **P0 < P1 < P2**.

```mermaid
sequenceDiagram
    participant P0 as P0 (F0)
    participant P1 as P1 (F1)
    participant P2 as P2 (F2)
    Note over P0,P2: les trois diffusent REQUEST(ts=5)
    Note over P1: F1 : P0 (5,0) passe avant lui (5,1) : il cède
    P1->>P0: TOKEN(F1)
    Note over P2: F2 : P1 (5,1) passe avant lui (5,2) : il cède
    P2->>P1: TOKEN(F2)
    Note over P0: F0 : il est le meilleur demandeur (P2 est après lui)<br/>F0 + F1 : P0 MANGE
    Note over P1: détient F2, attend F1 (chez P0)
    Note over P2: ne détient rien, attend
    Note over P0: fin du repas, RELEASE
    P0->>P1: TOKEN(F1)
    P0->>P2: TOKEN(F0)
    Note over P1: F1 + F2 : P1 MANGE
    Note over P1: fin du repas, RELEASE
    P1->>P2: TOKEN(F2)
    Note over P2: F2 + F0 : P2 MANGE
```

Il n'y a **pas de cycle** : P2 attend P1 et P0, P1 attend P0, et P0 n'attend personne. L'attente suit toujours l'ordre total, elle ne peut pas boucler.

### 6.3 Timeout pendant un transfert de jeton

P2 cède F2 à P1, mais la réponse 200 se perd : P2 ne sait pas si P1 a reçu le jeton.

```mermaid
sequenceDiagram
    participant P2
    participant P1
    Note over P2: F2 « en transit », seq=4
    P2->>P1: TOKEN(F2, seq=4)
    Note over P1: dernier seq vu pour F2 : 3<br/>4 > 3 : jeton accepté
    P1--xP2: 200 (perdu : timeout)
    Note over P2: pas de confirmation : on retransmet<br/>avec le MÊME numéro
    P2->>P1: TOKEN(F2, seq=4)
    Note over P1: 4 déjà vu : doublon ignoré
    P1->>P2: 200
    Note over P2: confirmé : F2 n'est plus « en transit »
```

L'émetteur ne reprend jamais un jeton en transit (pas de doublon possible) et ne l'oublie qu'après confirmation (pas de perte possible).

## 7. Propriétés et arguments

### 7.1 Exclusion mutuelle

Il existe exactement un jeton par fourchette. Un jeton ne change de mains que par R5 : il est retiré des jetons détenus **avant** d'être envoyé, et le destinataire refuse un numéro de séquence déjà vu. À tout instant, au plus un philosophe le détient. Pour manger il faut les deux jetons, donc deux voisins (qui partagent une fourchette) ne peuvent pas manger en même temps.

### 7.2 Absence d'interblocage

Considérons la demande en attente la plus prioritaire de tout le système, `T`. Tout philosophe qui détient un jeton dont `T` a besoin le lui cède dès qu'il connaît `T` et ne mange pas (R2) : `T` est la meilleure demande de sa file. Un repas se termine en temps fini, et la rediffusion périodique garantit que `T` finit par être connue de tous. Donc `T` obtient ses deux jetons et mange : le système progresse toujours. Une attente ne va que vers des demandes plus prioritaires ; comme l'ordre `(ts, id)` est total, **aucun cycle d'attente n'est possible**.

### 7.3 Absence de famine

Quand un philosophe reçoit une demande `R = (ts, id)`, son horloge dépasse `ts` (`h = max(h, ts) + 1`). Toutes ses demandes suivantes auront donc un horodatage plus grand que `ts`, et passeront après `R`. Chaque autre philosophe peut doubler `R` **au plus une fois** (avec une demande émise avant d'avoir reçu `R`). `R` finit par devenir la plus ancienne, donc la plus prioritaire, et par 7.2 elle est servie.

### 7.4 Ce que le protocole ne garantit pas

- **Philosophe mort avec une demande ou un jeton.** Sa demande reste dans les files et devient la plus prioritaire ; ses voisins lui cèdent leurs jetons, qui restent « en transit » pour toujours. On ne régénère pas un jeton perdu : sans détecteur de panne fiable, on risquerait un doublon, donc une violation de l'exclusion mutuelle. **Le protocole choisit la sûreté contre la vivacité.** Ce cas est reproduit par le test `unPhilosopheMortAvecUneDemandeAffameSesVoisins` et détecté dans les logs (avertissement « affamé depuis… ; pairs injoignables : … »). ZooKeeper (partie 3.4) règle ce cas grâce à ses nœuds éphémères.
- **Débit quand tous ont faim en permanence.** L'ordre total sert les demandes une par une : un jeton est cédé au plus prioritaire même s'il ne peut pas encore manger, ce qui crée un effet de convoi (mesuré : environ un mangeur à la fois au lieu de deux). C'est le prix d'une équité stricte.

## 8. Robustesse face au réseau

| Problème | Traitement |
|---|---|
| Message lent | Timeouts de connexion (300 ms) et de lecture (1 s) sur le client HTTP. |
| Message perdu | Retransmission avec délai exponentiel (50 ms, doublé jusqu'à 2 s, ±20 %). Uniquement des messages **idempotents** grâce à `reqId` et `seq`. |
| `TOKEN` non confirmé | Retransmis **sans limite**, avec le même `seq`. |
| `REQUEST` abandonné | Rediffusion périodique toutes les 2 s tant que le philosophe a faim. |
| `RELEASE` abandonné (pair injoignable trop longtemps) | **Auto-réparation** : le pair garde la demande terminée et finit par céder un jeton pour elle. Le destinataire voit que `forReqId` est une demande terminée et lui renvoie `RELEASE`. Sans cette règle, le jeton ferait des allers-retours sans fin (problème trouvé par le test de partition temporaire). |
| `RELEASE` arrivé avant le `REQUEST` | La file mémorise les `reqId` terminés : le `REQUEST` en retard est ignoré. |
| Pair pas encore inscrit dans Eureka | L'envoi échoue (« adresse inconnue ») et est retransmis. |

## 9. Événements publiés

Pour que le moniteur vérifie le protocole de l'extérieur, chaque transfert publie sur le topic Kafka `token-events` un `TokenEvent` (`SENT` chez l'émetteur, `RECEIVED` chez le destinataire), avec la fourchette comme clé. Le moniteur reconstruit le détenteur de chaque jeton à partir des numéros de séquence et signale tout jeton reçu deux fois (`GET /tokens`).
