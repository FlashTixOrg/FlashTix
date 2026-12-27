package ma.flashtix.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import ma.flashtix.notification.config.NotificationProperties;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class TicketSignerTest {

    private final TicketSigner signer = new TicketSigner(props("secret-a"));

    @Test
    void signedContentVerifies() {
        String qr = signer.sign("T-1", 42, 7L);
        assertThat(qr).startsWith("FTX1.T-1.42.7.");
        assertThat(signer.verify(qr)).isTrue();
    }

    @Test
    void tamperedOrForeignContentIsRejected() {
        String qr = signer.sign("T-1", 42, 7L);
        assertThat(signer.verify(qr.replace(".42.", ".43."))).isFalse();
        assertThat(new TicketSigner(props("secret-b")).verify(qr)).isFalse();
        assertThat(signer.verify("garbage")).isFalse();
    }

    private static NotificationProperties props(String secret) {
        return new NotificationProperties(false, "from@test", secret, "http://front", 100, Duration.ofHours(24));
    }
}
