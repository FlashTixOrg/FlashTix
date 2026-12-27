package ma.flashtix.booking.domain;

public enum RefundStatus {
    /** Client débité pour une commande déjà fermée : Payment doit encore rembourser. */
    REQUESTED,
    /** Remboursé par Payment. */
    DONE
}
