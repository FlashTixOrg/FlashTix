package ma.flashtix.waitingroom.service;

public enum QueueState {
    /** Dans la file, en attente d'admission. */
    WAITING,
    /** Admis : un jeton d'entrée valide a été délivré. */
    ADMITTED,
    /** Ni dans la file, ni admis (jamais inscrit, sorti, ou jeton expiré). */
    NOT_IN_QUEUE
}
