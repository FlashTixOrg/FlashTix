# FlaxTick

Backend Java Spring Boot organisé en services Maven, avec Spring Cloud Config,
Eureka et une API Gateway.

## Organisation

- `Backend/`: projet Maven parent et modules applicatifs.
- `Backend/config-repo/`: configuration centralisée des services.
- `Backend/config-server/`: serveur de configuration, port `8888`.
- `Backend/eureka-server/`: registre de services, port `8761`.
- `Backend/api-gateway/`: passerelle HTTP, port `8080`.
- `Backend/services/catalog-service/`: catalogue, port `8081`.
- `Backend/services/booking-service/`: réservation, port `8082`.

Les noms de répertoires sont sensibles à la casse sur certains systèmes. Le
dossier du projet s'appelle actuellement `Backend/`.

## Construire

Depuis la racine du dépôt, avec Java 17 et Maven installés :

```sh
mvn -f Backend/pom.xml test
```

## État de la structure

Le squelette des cinq modules Maven est présent. Les contrôleurs métier, le
client de catalogue pour les réservations, `docker-compose.yml` et les fichiers
d'initialisation PostgreSQL/Kafka/Keycloak restent à implémenter. Le dossier
d'infrastructure actuellement présent est vide et son nom est mal orthographié
(`infrastrucrture/`); aucun fichier de déploiement n'est fourni à ce stade.
