package ma.flashtix.booking.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Fait passer une par une les réservations d'un même client pour un même événement.
 * Sans cela, deux requêtes simultanées de 4 billets passeraient toutes les deux le plafond.
 * Verrou PostgreSQL : valable entre plusieurs instances, libéré à la fin de la transaction.
 */
@Component
public class TicketLimitLock {

    private final JdbcTemplate jdbc;

    public TicketLimitLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** À appeler dans une transaction. */
    public void acquire(String clientId, Long eventId) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))",
                rs -> { }, clientId + ":" + eventId);
    }
}
