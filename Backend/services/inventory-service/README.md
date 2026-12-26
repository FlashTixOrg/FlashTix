# Inventory — contrat de verrouillage pour Booking

Les deux opérations internes utilisent un jeton de service Keycloak dont le client
(`azp`) correspond à `inventory.booking-client-id` (par défaut `booking-service`).
Le stock disponible provient des lignes `DISPONIBLE` de la table `seats` de l’événement.

| Opération | Requête | Réponse |
| --- | --- | --- |
| Bloquer | `PUT /internal/inventory/holds/{bookingId}` avec `{"eventId":7,"quantity":2,"seats":["A12","A13"]}` | 204 si tout le lot est bloqué, 409 si indisponible ou si l’identifiant est réutilisé avec une autre sélection |
| Libérer | `DELETE /internal/inventory/holds/{bookingId}` | 204, y compris pour un verrou déjà libéré ou inconnu |

Une quantité de 1 à 4 avec `seats: []` demande une attribution en admission générale.
Les deux modes utilisent le même stock. Une sélection invalide donne un 400.
Un nouvel essai identique pendant les cinq minutes conserve l’échéance initiale.
Après expiration ou annulation, une nouvelle réservation utilise un nouveau `bookingId`.

PostgreSQL conserve l’association commande–places et son échéance. Les transactions
sont sérialisées par commande et par événement. Redis pose tous les verrous du lot
dans un script atomique et les fait expirer à cette même échéance. La libération
vérifie le propriétaire de chaque clé.
Booking peut aussi fournir `clientEmail` dans le corps du PUT pour permettre
à Notification d’envoyer le courriel d’expiration.

## Paiement et expiration

Inventory consomme `payment.succeeded` et `payment.failed` dans le groupe
`inventory-service`. Il retrouve les places à partir du blocage enregistré pour
le `bookingId`. Un succès dans le délai les passe à `VENDUE` en PostgreSQL. Un
échec ferme le blocage et retire uniquement ses verrous Redis. Les répétitions
ne revendent ni ne libèrent une deuxième fois les places. Un succès traité après
la fermeture ne reprend aucune place. Son identifiant de paiement, si fourni,
est conservé dans `inventory_holds.late_payment_id` pour rapprochement.
Le remboursement relève de Payment.

Toutes les 15 secondes, Inventory repère les blocages arrivés à échéance et
enregistre leur état `EXPIRED`. La ligne PostgreSQL sert aussi de boîte d’envoi :
Inventory publie `hold.expired` avec le `bookingId` en clé et marque l’envoi
après l’acquittement Kafka. Si le processus s’arrête entre l’acquittement
et la validation en base, le message peut être réémis. Les destinataires
doivent traiter les doublons pour une même commande. Les anciennes réservations
et les appels sans `clientEmail` produisent une expiration exploitable par Booking,
mais Notification a besoin de l’adresse pour envoyer le courriel.


## Vérification

Les tests d’intégration utilisent une base PostgreSQL et un Redis dédiés aux tests.
Depuis `Backend`, renseigner l’URL JDBC et les identifiants de la base de test ainsi
que le port de Redis, par exemple :

```sh
INVENTORY_TEST_JDBC_URL=jdbc:postgresql://localhost:55432/inventory_test \
SPRING_DATASOURCE_USERNAME=postgres \
SPRING_DATA_REDIS_PORT=56379 \
mvn -pl services/inventory-service test
```

Si PostgreSQL demande un mot de passe, utiliser `SPRING_DATASOURCE_PASSWORD`.
La suite crée ses propres événements et utilise des JWT de test.

Pour inclure les tests des messages Kafka, fournir également `INVENTORY_TEST_KAFKA`
avec l’adresse d’un broker de test contenant les quatre topics du projet.

## Initialiser le stock lors de la publication

Après validation de l’événement, Catalog appelle `PUT /internal/inventory/events/{eventId}/stock`
avec son jeton de service (`azp=catalog-service`, configurable via `inventory.catalog-client-id`).
Pour un événement à tarif unique, `{"capacity":500}` initialise 500 admissions générales.
Pour plusieurs catégories, le corps peut prendre cette forme :

```json
{"categories":[{"code":"VIP","capacity":2,"seats":["A1","A2"]},{"code":"FOSSE","capacity":500}]}
```

Un code de catégorie est unique dans l’événement (1 à 64 lettres ASCII, chiffres,
tirets ou soulignements). Chaque catégorie contient de 1 à 100 000 places. Sans plan
numéroté, Inventory attribue des identifiants internes préfixés par `@ga:`.
Les numéros explicites sont uniques au sein de l’événement.
Le PUT renvoie 204 à la création et lors d’une répétition du même plan.
Un plan invalide renvoie 400. Une modification du stock déjà initialisé renvoie 409.
Les anciennes places dont les numéros figurent dans le plan gardent leur état et leurs verrous.
L’opération est transactionnelle pour l’ensemble des catégories.

Booking peut ajouter `"category":"FOSSE"` au PUT de verrouillage. Pour une
demande sans numéro de place sur un événement à plusieurs catégories, ce champ
est obligatoire. Les événements à catégorie unique acceptent le contrat historique.
Le raccordement de cette API au processus de publication appartient à Catalog.

## Disponibilité et notification de Catalog

Catalog appelle `GET /internal/inventory/events/{eventId}/availability` avec son JWT
pour obtenir le nombre de places réservables par catégorie et au total. Un événement
sans stock renvoie 404. Un billet bloqué cesse de compter comme disponible jusqu’à
sa libération ou son échéance ; un billet vendu reste indisponible.
Exemple de réponse :

```json
{"eventId":7,"available":3,"categories":[{"code":"FOSSE","capacity":3,"available":3},{"code":"VIP","capacity":2,"available":0}]}
```

Le topic `inventory.availability.changed` porte l’état initial et chaque passage
entre zéro et au moins une place réservable pour l’ensemble de l’événement.
La clé Kafka est l’identifiant d’événement, la valeur contient `eventId`,
`revision` et `full`. La transition est enregistrée dans la transaction de stock,
puis envoyée avec reprise après panne. Catalog conserve la révision la plus récente
et expose `stockStatus` dans ses réponses événement : `COMPLET`, `DISPONIBLE`,
ou null en attendant la première synchronisation. Ce champ décrit le stock ;
la décision d’ouvrir les ventes dépend également du calendrier et de la modération.
Sur une infrastructure Compose existante, exécuter `docker compose run --rm kafka-init`
pour créer le topic avant le déploiement.
