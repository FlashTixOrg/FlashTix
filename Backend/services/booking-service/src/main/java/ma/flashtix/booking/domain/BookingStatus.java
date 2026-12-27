package ma.flashtix.booking.domain;

/**
 * Une commande PENDING peut prendre les trois autres statuts. Ensuite, seule une commande CONFIRMED change
 * encore : elle devient CANCELLED si l'événement est annulé. Le remboursement est suivi par RefundStatus.
 */
public enum BookingStatus {
    /** En attente de paiement, places verrouillées. */
    PENDING,
    /** Paiement réussi. */
    CONFIRMED,
    /** Annulée par le client, paiement échoué ou événement annulé. */
    CANCELLED,
    /** Non payée avant l'échéance. */
    EXPIRED
}
