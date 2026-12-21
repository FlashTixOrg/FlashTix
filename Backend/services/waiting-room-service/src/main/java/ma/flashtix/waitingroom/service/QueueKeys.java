package ma.flashtix.waitingroom.service;

/** Noms des clés Redis de la salle d'attente. */
final class QueueKeys {

    static final String ACTIVE_EVENTS = "wr:events";
    static final String TOKEN_PREFIX = "wr:token:";

    private QueueKeys() {
    }

    static String queue(long eventId) {
        return "wr:event:" + eventId + ":queue";
    }

    static String arrivalCounter(long eventId) {
        return "wr:event:" + eventId + ":seq";
    }

    static String admissionThrottle(long eventId) {
        return "wr:event:" + eventId + ":admission-lock";
    }

    static String admittedPrefix(long eventId) {
        return "wr:event:" + eventId + ":admitted:";
    }

    static String admitted(long eventId, String clientId) {
        return admittedPrefix(eventId) + clientId;
    }

    static String token(String token) {
        return TOKEN_PREFIX + token;
    }
}
