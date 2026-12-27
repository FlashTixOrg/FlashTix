package ma.flashtix.payment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

/**
 * Résultat définitif du paiement d'une commande. La ligne sert aussi de boîte d'envoi Kafka :
 * {@code message} est publié par PaymentPublisher, puis {@code publishedAt} est renseigné.
 */
@Entity
@Table(name = "payments",
        // Contrainte nommée : ddl-auto l'ajoute aussi à une table qui existe déjà
        uniqueConstraints = @UniqueConstraint(name = "uk_payments_idempotency_key", columnNames = "idempotencyKey"),
        indexes = {
        @Index(columnList = "bookingId"),
        @Index(columnList = "eventId,status"),
        @Index(columnList = "publishedAt"),
        @Index(columnList = "status,refundPublishedAt")
})
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Unique en base : la même clé ne peut jamais produire deux débits. */
    @Column(length = 100)
    private String idempotencyKey;

    private Long bookingId;
    private Long eventId;

    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    private PaymentStatus status;

    /** Motif du refus, null si le paiement est accepté. */
    private String failureReason;

    private LocalDateTime createdAt;
    private LocalDateTime refundedAt;

    /** Message Kafka en JSON. */
    @Column(length = 8000)
    private String message;
    private LocalDateTime publishedAt;
    /** Le client a été prévenu du remboursement. */
    private LocalDateTime refundPublishedAt;

    protected Payment() {
    }

    public Payment(String idempotencyKey, Long bookingId, Long eventId, BigDecimal amount, LocalDateTime now) {
        this.idempotencyKey = idempotencyKey;
        this.bookingId = bookingId;
        this.eventId = eventId;
        this.amount = amount.setScale(2, RoundingMode.HALF_UP);
        this.createdAt = now;
    }

    /** @param refusal motif du refus, null si la banque accepte */
    public void settle(String refusal) {
        this.status = refusal == null ? PaymentStatus.SUCCEEDED : PaymentStatus.FAILED;
        this.failureReason = refusal;
    }

    public void prepareMessage(String json) {
        this.message = json;
    }

    public void markPublished(LocalDateTime now) {
        this.publishedAt = now;
    }

    public void markRefundPublished(LocalDateTime now) {
        this.refundPublishedAt = now;
    }

    /** @return false si le paiement avait été refusé : il n'y a rien à rembourser */
    public boolean refund(LocalDateTime now) {
        if (status == PaymentStatus.SUCCEEDED) {
            status = PaymentStatus.REFUNDED;
            refundedAt = now;
        }
        return status == PaymentStatus.REFUNDED;
    }

    /** Un paiement remboursé avait bien été accepté : un nouvel envoi reçoit le premier résultat. */
    public boolean isAccepted() {
        return status != PaymentStatus.FAILED;
    }

    public Long getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Long getBookingId() { return bookingId; }
    public Long getEventId() { return eventId; }
    public BigDecimal getAmount() { return amount; }
    public PaymentStatus getStatus() { return status; }
    public String getFailureReason() { return failureReason; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getRefundedAt() { return refundedAt; }
    public String getMessage() { return message; }
    public LocalDateTime getPublishedAt() { return publishedAt; }
}
