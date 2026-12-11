#!/bin/bash

# On se place dans le dossier backend du projet
cd ~/Desktop/Flashtix/backend || { echo "Erreur : dossier introuvable"; exit 1; }

# On sauvegarde le chemin absolu actuel
CURRENT_DIR=$(pwd)

# Fonction pour ouvrir un nouvel onglet dans le Terminal Mac
start_in_new_tab() {
    local MODULE=$1
    echo "▶ Lancement de $MODULE..."
    
    # Utilisation de $CURRENT_DIR qui est plus sûr que $PWD
    osascript -e "tell application \"Terminal\" to do script \"cd '$CURRENT_DIR' && mvn -pl '$MODULE' spring-boot:run\""
    
    # Pause pour laisser le service démarrer (10s pour les infra, 5s pour les autres suffisent)
    sleep 10
}

# 1. Infrastructure
start_in_new_tab "config-server"
start_in_new_tab "eureka-server"
start_in_new_tab "api-gateway"

# 2. Services métier
start_in_new_tab "services/catalog-service"
start_in_new_tab "services/booking-service"
start_in_new_tab "services/inventory-service"
start_in_new_tab "services/payment-service"
start_in_new_tab "services/notification-service"
start_in_new_tab "services/waiting-room-service"

echo "✅ Tous les services sont lancés."