package ma.flashtix.payment.domain;

public enum PaymentStatus {
    SUCCEEDED,
    FAILED,
    /** Paiement accepté puis remboursé (simulé). */
    REFUNDED
}
