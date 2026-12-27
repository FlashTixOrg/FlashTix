package ma.flashtix.waitingroom.web.dto;

/** Vue organisateur / administrateur de la file d'un événement. */
public record QueueStatsResponse(
        long eventId,
        long waiting,
        int batchSize,
        long admissionIntervalSeconds,
        long admissionsPerMinute,
        long estimatedDrainSeconds) {
}
