package ma.flashtix.booking.domain;

/** Seule une commande PENDING peut changer de statut ; les trois autres sont définitifs. */
public enum BookingStatus {
    /** En attente de paiement, places verrouillées. */
    PENDING,
    /** Paiement réussi. */
    CONFIRMED,
    /** Annulée par le client ou paiement échoué. */
    CANCELLED,
    /** Non payée avant l'échéance. */
    EXPIRED
}
