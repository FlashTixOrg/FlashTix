# 🎟️ FlashTix - Plateforme de Billetterie Microservices

Bienvenue sur le dépôt officiel du projet **FlashTix**. 
Ce document est le guide de référence pour l'équipe. Il explique l'architecture, les technologies utilisées, comment lancer le projet sur votre machine, et comment interagir avec les différents services.

---

## 🏗️ 1. Architecture du Projet

Le projet est basé sur une architecture **Microservices** avec **Spring Cloud**. Chaque service possède sa propre base de données (Database per Service) pour garantir l'indépendance et la scalabilité.

```text
FlashTix/
├── backend/
│   ├── config-repo/          <-- Fichiers de configuration centralisés (YAML)
│   ├── config-server/        <-- Serveur de configuration (Port 8888)
│   ├── eureka-server/        <-- Annuaire des services (Port 8761)
│   ├── api-gateway/          <-- Point d'entrée unique (Port 8080)
│   └── services/
│       ├── catalog-service/       <-- Gestion des événements (Port 8081)
│       ├── booking-service/       <-- Gestion des réservations (Port 8082)
│       ├── inventory-service/     <-- Gestion des places (Port 8083)
│       ├── payment-service/       <-- Gestion des paiements (Port 8085)
│       ├── notification-service/  <-- Envoi d'emails (Port 8086)
│       └── waiting-room-service/  <-- File d'attente (Port 8087)
├── frontend/                 <-- Application Angular (À venir)
├── docker-compose.yml        <-- Infrastructure (Bases de données, Kafka, Keycloak)
├── start.sh                  <-- Script pour lancer tous les microservices
└── README.md                 <-- Ce fichier
```

---

## 🛠️ 2. Les Technologies Utilisées

| Technologie | Rôle | Statut |
| :--- | :--- | :--- |
| **Java 17** | Langage de programmation | ✅ Installé |
| **Spring Boot 3.3.6** | Framework backend | ✅ Configuré |
| **Spring Cloud** | Outils microservices (Eureka, Gateway, Config) | ✅ Configuré |
| **PostgreSQL** | Bases de données relationnelles (1 par service) | ✅ Docker |
| **Redis** | Cache et gestion des verrous (Inventory) | ✅ Docker |
| **Apache Kafka** | Communication asynchrone (Événements) | ✅ Docker |
| **Keycloak** | Sécurité (OAuth2, JWT, Rôles) | ✅ Docker |
| **Angular** | Frontend (3 espaces : Client, Organisateur, Admin) | ⏳ À venir |

---

## 🐳 3. L'Infrastructure (Docker)

Toutes les technologies d'infrastructure tournent dans des conteneurs Docker. **Vous n'avez rien à installer manuellement** (sauf Docker Desktop).

### Les conteneurs disponibles :
1.  **postgres-catalog** (Port 5432) : Base de données pour les événements.
2.  **postgres-booking** (Port 5433) : Base de données pour les réservations.
3.  **postgres-inventory** (Port 5434) : Base de données pour les places.
4.  **postgres-payment** (Port 5435) : Base de données pour les paiements.
5.  **redis** (Port 6379) : Cache ultra-rapide pour les verrous (Inventory).
6.  **kafka** (Port 9092) : Bus de messages asynchrone (mode KRaft, sans ZooKeeper).
7.  **keycloak** (Port 8180) : Serveur d'authentification et de sécurité.

8.  **mailpit** (Ports 1025 SMTP / 8025 web) : capture les emails envoyés par Notification. Interface : [http://localhost:8025](http://localhost:8025).

S'y ajoutent deux conteneurs qui ne restent pas allumés :
*   **kafka-init** : crée les topics Kafka au démarrage puis s'arrête (statut `Exited (0)`, c'est normal).
*   **redpanda-console** (Port 9000) : interface web Kafka, lancée uniquement avec le profil `tools` (voir section 8).

### 🚀 Comment lancer l'infrastructure ?
À la racine du projet (`FlashTix/`), ouvrez un terminal et tapez :
```bash
docker-compose up -d
```
*Pour vérifier que tout tourne, tapez `docker ps`. Vous devez voir 8 conteneurs.*

---

## 💻 4. Comment lancer les Microservices

**Prérequis** : Avoir Java 17 configuré (`java -version`).

### Option A : Lancer tout d'un coup (Script)
Nous avons un script qui ouvre un terminal pour chaque service. À la racine du projet :
```bash
chmod +x start.sh
./start.sh
```

### Option B : Lancer manuellement (Recommandé pour le debug)
Ouvrez un terminal dans le dossier `backend/` et lancez les services **dans cet ordre exact** :

1.  **Config Server** (obligatoire en premier)
    ```bash
    mvn -pl config-server spring-boot:run
    ```
2.  **Eureka Server**
    ```bash
    mvn -pl eureka-server spring-boot:run
    ```
3.  **API Gateway**
    ```bash
    mvn -pl api-gateway spring-boot:run
    ```
4.  **Les services métier** (dans n'importe quel ordre)
    ```bash
    mvn -pl services/catalog-service spring-boot:run
    mvn -pl services/booking-service spring-boot:run
    mvn -pl services/inventory-service spring-boot:run
    mvn -pl services/payment-service spring-boot:run
    mvn -pl services/notification-service spring-boot:run
    mvn -pl services/waiting-room-service spring-boot:run
    ```

### 🌐 Vérification
*   **Eureka (Annuaire)** : Ouvrez [http://localhost:8761](http://localhost:8761). Vous devez voir les 8 services enregistrés.

---

## 🔒 5. La Sécurité avec Keycloak

Keycloak gère l'authentification. Les routes `/api/events/**` sont publiques, mais les routes `/api/bookings/**` nécessitent un token JWT.

### Accéder à l'interface Keycloak
*   **URL** : [http://localhost:8180](http://localhost:8180)
*   **Admin** : `admin` / `admin`
*   **Realm** : `flashtix`

### Les Utilisateurs de test (créés dans le Realm `flashtix`)
| Utilisateur | Mot de passe | Rôle |
| :--- | :--- | :--- |
| `client1` | `client1` | CLIENT |
| `organizer1` | `organizer1` | ORGANIZER |
| `admin1` | `admin1` | ADMIN |

### Les clients de service (à créer dans le Realm `flashtix`)
Les services s'appellent entre eux avec leur propre jeton. Payment et Inventory vérifient l'identifiant du client (claim `azp`).

| Client Keycloak | Appelle |
| :--- | :--- |
| `booking-service` | Payment (payer, rembourser), Inventory (verrouiller, libérer) |
| `catalog-service` | Inventory (créer le stock, lire les places restantes), Payment (annuler un événement) |

Pour chacun : *Client authentication* et *Service accounts roles* activés, les autres flux désactivés.

### Comment obtenir un token pour tester les APIs ?
Utilisez `curl` pour obtenir un token :
```bash
curl -X POST http://localhost:8180/realms/flashtix/protocol/openid-connect/token \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "client_id=flashtix-frontend" \
  -d "username=client1" \
  -d "password=client1" \
  -d "grant_type=password"
```
Copiez l'`access_token` et utilisez-le dans vos requêtes :
```bash
curl -H "Authorization: Bearer <VOTRE_TOKEN>" http://localhost:8080/api/bookings/me
```

---

## 🗄️ 6. Les Bases de Données (PostgreSQL)

Chaque service a sa propre base de données. Pour voir les données, vous pouvez utiliser **pgAdmin** ou **DBeaver**.

**Paramètres de connexion (depuis votre machine locale) :**
| Base de données | Hôte | Port | Database | User | Password |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Catalog** | `localhost` | `5432` | `catalog_db` | `user` | `password` |
| **Booking** | `localhost` | `5433` | `booking_db` | `user` | `password` |
| **Inventory** | `localhost` | `5434` | `inventory_db` | `user` | `password` |
| **Payment** | `localhost` | `5435` | `payment_db` | `user` | `password` |

*Note : Grâce à `ddl-auto: update` dans Spring Boot, les tables sont créées automatiquement au démarrage des services.*

---

## ⚡ 7. Redis (Inventory Service)

Redis est utilisé dans `inventory-service` pour deux choses :
1.  **Le cache** : Accélérer la lecture des stocks.
2.  **Les verrous (Locks)** : Empêcher deux personnes d'acheter la même place en même temps (verrou de 5 minutes).

Redis n'a pas d'interface graphique par défaut, mais vous pouvez tester son fonctionnement via les APIs de l'Inventory :
*   `POST /api/inventory/redis/test` (Écrire)
*   `GET /api/inventory/redis/test` (Lire)

---

## 📨 8. Kafka (Communication Asynchrone)

Kafka tourne en mode **KRaft** (un seul nœud, sans ZooKeeper), avec un heap limité à 256 Mo.

**Payment** publie `payment.succeeded` et `payment.failed` ; Booking, Inventory et Notification les lisent. Booking et Inventory publient `hold.expired`.


*   **Depuis les services lancés avec `mvn`** : `localhost:9092` (déjà configuré dans `config-repo/application.yml`).
*   **Depuis un autre conteneur** : `kafka:29092`.

### Les topics
Le conteneur `kafka-init` crée ces 3 topics (3 partitions, réplication 1). La création automatique de topics est désactivée.

| Topic | Rôle |
| :--- | :--- |
| `payment.succeeded` | Paiement réussi : Inventory passe les places en VENDUE, Booking confirme la commande |
| `payment.failed` | Paiement échoué : Inventory libère les places, Booking annule la commande. Avec `refunded: true`, paiement remboursé : Notification prévient le client. |
| `hold.expired` | Verrou de 5 minutes expiré : la commande passe à EXPIRÉE |

Pour vérifier les topics en ligne de commande :
```bash
docker exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 --list
```

### Les classes de messages
Chaque service a sa propre copie des noms de topics (`config/KafkaTopics`) et des messages (`messaging/event/`) : pas de module partagé. Les champs doivent rester **identiques** dans tous les services, y compris Notification.

| Topic | Classe | Publié par | Lu par |
| :--- | :--- | :--- | :--- |
| `payment.succeeded` | `PaymentSucceededEvent` (+ `TicketInfo`) | Payment | Booking, Inventory, Notification |
| `payment.failed` | `PaymentFailedEvent` | Payment | Booking, Inventory, Notification |
| `hold.expired` | `HoldExpiredEvent` | Booking, Inventory | Notification |

`bookingId` et `clientEmail` sont obligatoires dans chaque message. Un message peut arriver deux fois : chaque consommateur doit ignorer les doublons.

### Ouvrir la console Kafka (Redpanda Console)
La console n'est pas lancée par défaut, pour économiser la mémoire. Pour la démarrer :
```bash
docker compose --profile tools up -d redpanda-console
```
Puis ouvrez [http://localhost:9000](http://localhost:9000). Pour l'arrêter : `docker compose stop redpanda-console`.

---

## 🧾 8 sexies. Booking Service : appels aux autres services

| Service | Moyen | Jeton envoyé | En cas de panne |
| :--- | :--- | :--- | :--- |
| Catalog | WebClient, circuit breaker et retry | aucun (public) | 503 |
| Waiting-room | OpenFeign | celui du client | 503. Appelé seulement pour les ventes flash. |
| Inventory | OpenFeign | jeton de service | 503 ; un verrou déjà posé expire au bout de 5 minutes |
| Payment | OpenFeign, circuit breaker, retry et délai maximum | jeton de service | 503 « Paiement indisponible, réessayez » ; la commande reste payable jusqu'à son échéance |

**Ventes ouvertes** : Booking refuse (409) tant que Catalog n'annonce pas `VENTES_OUVERTES`. Un événement `COMPLET` est transmis à Inventory, qui sait si une place vient d'être libérée.
**Catégories** : `POST /api/bookings` accepte `category`, le `code` d'une entrée de `ticketCategories`. Il est obligatoire dès que l'événement a plusieurs catégories, même au même prix. Le prix vient toujours de Catalog.
**Remboursements** : le champ `refund` d'une commande vaut `null`, `REQUESTED` ou `DONE`.
*   Événement annulé : Catalog appelle `PUT /internal/bookings/events/{eventId}/cancellation` après Payment ; les commandes payées passent à `CANCELLED` avec `refund: DONE`.
*   Paiement arrivé après la fermeture de la commande : ne devrait plus arriver (voir ci-dessous). Par sécurité, Booking demande alors le remboursement à Payment, toutes les 15 s jusqu'à ce qu'il réponde.

**Pas de double vente, pas de débit pour rien** :
*   Avant de payer, Booking demande à Inventory de garder les places jusqu'au résultat (24 h au plus). Si elles ne sont plus réservées, le client n'est pas débité (409).
*   Dès qu'un paiement a commencé, la commande n'expire plus toute seule. Si Payment n'a pas répondu à l'échéance, Booking lui redemande le résultat avec `resultOnly: true` : Payment renvoie le résultat connu, ou refuse définitivement sans débiter.

Le retry sur Payment ne débite pas deux fois : la même clé d'idempotence est renvoyée. Réglages dans `config-repo/booking-service.yml`.
Le client Keycloak `booking-service` a pour secret `booking-secret`, ou la variable d'environnement `BOOKING_CLIENT_SECRET` (`catalog-secret` et `CATALOG_CLIENT_SECRET` pour `catalog-service`).

---

## 🎫 8 quinquies. Catalog Service

| Méthode | Route | Rôle Keycloak | Effet |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/events` | public | Recherche paginée par 12 : `city`, `category`, `from`, `to`, `minPrice`, `maxPrice`, `page` |
| `GET` | `/api/events/{id}` | public | Détail et places restantes. Un événement non publié n'est visible que par son organisateur et les admins. |
| `POST` / `PUT` | `/api/events`, `/api/events/{id}` | `ORGANIZER` | Créer, modifier (brouillon uniquement, et seulement les siens) |
| `POST` | `/api/events/{id}/submit` | `ORGANIZER` | Soumettre à validation |
| `GET` | `/api/events/mine` | `ORGANIZER` | Ses événements |
| `GET` | `/api/events/pending` | `ADMIN` | Événements à valider |
| `POST` | `/api/events/{id}/approve`, `/reject`, `/suspend`, `/resume`, `/cancel` | `ADMIN` | `reject` et `suspend` demandent `{"reason": "..."}` |
| `PUT` / `GET` | `/api/organizers/me` | `ORGANIZER` | Demander la validation de son compte (`{"companyName": "..."}`), voir son statut |
| `GET` / `POST` | `/api/organizers?status=`, `/api/organizers/{id}/approve`, `/reject` | `ADMIN` | Valider les comptes organisateurs |

**Cycle de vie** : `BROUILLON` → `EN_ATTENTE` → `PUBLIE` → `VENTES_OUVERTES` ⇄ `COMPLET` → `TERMINE`, avec `SUSPENDU` et `ANNULE` décidés par l'administrateur.
*   **Validation** : Catalog crée d'abord le stock dans Inventory. Si Inventory ne répond pas, l'événement reste `EN_ATTENTE`.
*   **Automatique** : ouverture à `salesOpenAt` (vérifiée toutes les 10 s), places restantes lues chez Inventory toutes les 30 s, `TERMINE` 4 h après le début.
*   **Annulation** : Catalog demande les remboursements à Payment, puis prévient Booking. Il réessaie chaque minute si l'un des deux ne répond pas.
*   **Cache** : les recherches restent 60 s dans Redis. Si Redis est arrêté, le catalogue lit PostgreSQL.

⚠️ `price` est le prix unique de l'événement. Il vaut `null` si les catégories ont des prix différents : le client choisit alors sa catégorie à la réservation.

---

## 💳 8 quater. Payment Service

Paiement **simulé**, appelé uniquement par les autres services (aucune route dans la Gateway).

| Méthode | Route | Appelé par | Rôle |
| :--- | :--- | :--- | :--- |
| `POST` | `/internal/payments` | Booking | Payer une commande. Répond 200 avec `outcome` : `ACCEPTED` ou `REFUSED`. |
| `PUT` | `/internal/payments/bookings/{bookingId}/refund` | Booking | Rembourser une commande (404 si aucun paiement accepté). |
| `PUT` | `/internal/payments/events/{eventId}/cancellation` | Catalog | Rembourser tous les paiements d'un événement annulé et refuser les suivants. |

**Pas de double débit** : `idempotencyKey` est unique en base et écrite avant le débit. La même clé renvoie toujours le premier résultat, même si deux appels arrivent en même temps. La même clé pour une autre commande donne un 409.
**Aucun résultat perdu** : le message Kafka est enregistré avec le paiement, puis envoyé dans la seconde. Si Kafka est arrêté, il part à son retour.
**Tester la compensation** : `payment.failure-rate` dans `config-repo/payment-service.yml` (`0.3` = 30 % de refus, `1` = tout refuser).

---

## 🚪 8 bis. Waiting-room Service (salle d'attente)

File d'attente virtuelle par événement, entièrement dans **Redis** (aucune base PostgreSQL).
Le client est identifié par le `sub` de son JWT ; il faut le rôle `CLIENT` (sauf `stats` : `ADMIN` ou `ORGANIZER`).

| Méthode | Route | Rôle |
| :--- | :--- | :--- |
| `POST` | `/api/queue/{eventId}/join` | Rejoindre la file. Idempotent : un second appel garde la position. `404` si l'événement n'existe pas, `409` si ce n'est pas une vente flash ouverte. |
| `GET` | `/api/queue/{eventId}/status` | Position + attente estimée, ou `ADMITTED` avec le jeton d'entrée (à appeler toutes les 3 s). |
| `DELETE` | `/api/queue/{eventId}` | Quitter la file / rendre son jeton. |
| `GET` | `/api/queue/tokens/{token}/validate?eventId=` | Appelé par **Booking** (Feign, jeton du client propagé) : `{ "valid": true/false, "reason": ... }`. |
| `GET` | `/api/queue/{eventId}/stats` | Nombre de personnes en attente, débit d'admission. |

**Fonctionnement** : toutes les 6 s, les 50 premiers de chaque file reçoivent un jeton valable 10 minutes (soit 500 personnes / minute).
Ces valeurs se règlent dans `config-repo/waiting-room-service.yml` (`waiting-room.batch-size`, `admission-interval`, `token-ttl`).
Les opérations sensibles sont des scripts Lua (`src/main/resources/scripts/`) : atomiques, et un seul lot par intervalle même avec plusieurs instances du service.

| Clé Redis | Type | Contenu |
| :--- | :--- | :--- |
| `wr:event:{id}:queue` | ZSET | clients en attente, score = numéro d'arrivée |
| `wr:event:{id}:admitted:{client}` | STRING (TTL) | jeton du client admis |
| `wr:token:{jeton}` | HASH (TTL) | `clientId`, `eventId`, `expiresAt` |
| `wr:events` | SET | événements ayant une file active |

**Ventes flash ouvertes seulement** : avant d'inscrire un client, le service lit `GET /api/events/{id}` chez Catalog (réponse positive gardée 10 s). Si Catalog est en panne, `join` répond `503` ; les clients déjà dans la file gardent leur place.
**Un passage = une réservation** : dès que la commande est enregistrée, Booking rend le jeton d'entrée (`DELETE /api/queue/{eventId}`). Pour réserver à nouveau, il faut refaire la file.

---

## ✉️ 8 ter. Notification Service

Pas de base PostgreSQL, pas d'API métier : le service **réagit aux messages Kafka** et envoie des emails HTML (gabarits Thymeleaf dans `src/main/resources/templates/email/`).
En développement, les emails arrivent dans **Mailpit** : [http://localhost:8025](http://localhost:8025).

| Topic | Email envoyé |
| :--- | :--- |
| `payment.succeeded` | Confirmation + un **QR code signé** par billet (image intégrée) + **PDF des billets** en pièce jointe |
| `payment.failed` | Échec du paiement, places libérées, lien pour réserver à nouveau. Avec `refunded: true` : email de remboursement, et le rappel est supprimé. |
| `hold.expired` | Réservation expirée, places remises en vente |

### Contrat des messages (JSON, à respecter par Payment / Booking)
Les champs **`bookingId`** et **`clientEmail`** sont obligatoires ; sans eux, le message est journalisé et ignoré. Les autres champs sont facultatifs, les champs inconnus sont ignorés.

```jsonc
// payment.succeeded
{ "bookingId": 101, "clientEmail": "sara@example.com", "clientName": "Sara",
  "eventId": 7, "eventTitle": "Concert Tanger", "eventDate": "2026-06-20T20:00:00", "venue": "Tanger",
  "amount": 600, "currency": "MAD",
  "tickets": [ { "ticketId": "T-1", "seat": "A12", "category": "Tribune", "price": 300 } ] }
  // sans "tickets" : "quantity" billets (1 par défaut) numérotés <bookingId>-1, -2...

// payment.failed
{ "bookingId": 101, "clientEmail": "...", "clientName": "...", "eventId": 7, "eventTitle": "...", "reason": "carte refusée" }
  // "refunded": true et "amount" : le paiement avait réussi puis a été remboursé

// hold.expired
{ "bookingId": 101, "clientEmail": "...", "clientName": "...", "eventId": 7, "eventTitle": "...", "seats": ["A12", "A13"] }
```

**Rappel** : à la réception de `payment.succeeded`, Notification garde le rappel dans Redis (`notif:reminders:due`, `notif:reminders:data`) et l'envoie elle-même 24 h avant l'événement (`notification.reminder-before`). Un achat fait moins de 24 h avant n'a pas de rappel. Si l'envoi échoue, nouvel essai 5 minutes plus tard, jusqu'au début de l'événement.

**QR code** : contenu `FTX1.<ticketId>.<bookingId>.<eventId>.<signature HMAC-SHA256>`, signé avec `notification.ticket-secret` (`TicketSigner.verify` pour le contrôle à l'entrée).
**PDF** : `TicketPdfGenerator` (OpenPDF) crée `flashtix-billets-<bookingId>.pdf`, une page A4 par billet. Si la génération échoue, l'email part quand même, avec les QR codes intégrés.
**Idempotence** : un même (type, `bookingId`) n'envoie qu'un email, même si le message est relivré.
Pour lancer le service sans SMTP : `notification.mail-enabled: false` (les emails sont seulement journalisés).

---

## 🚦 9. État d'avancement du projet

- [x] Infrastructure Docker (Postgres, Redis, Kafka, Keycloak)
- [x] Squelette des 6 microservices + Eureka + Gateway + Config
- [x] Connexion aux bases de données PostgreSQL
- [x] Sécurité de base avec Keycloak (JWT validé par la Gateway)
- [x] Câblage de Kafka (Producteurs / Consommateurs)
- [ ] Développement du Frontend Angular
- [ ] Logique métier (Saga de réservation, Verrou Redis)

---

## 🤝 10. Règles pour l'équipe

1.  **Ne jamais pousser de fichiers `target/` ou `.idea/`** sur Git.
2.  **Toujours tester `mvn clean install`** à la racine de `backend/` avant de pousser.
3.  **Chacun lance son propre `docker-compose up -d`** sur sa machine. Les données sont locales.
4.  **Les configurations sensibles** (mots de passe, secrets) doivent être dans `config-repo/` pour l'instant, mais seront déplacées vers des variables d'environnement en production.
```