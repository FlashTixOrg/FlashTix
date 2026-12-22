package ma.flashtix.payment.config;

/** Noms des topics Kafka (créés par le conteneur kafka-init). */
public final class KafkaTopics {

    public static final String PAYMENT_SUCCEEDED = "payment.succeeded";
    public static final String PAYMENT_FAILED = "payment.failed";

    private KafkaTopics() {
    }
}
