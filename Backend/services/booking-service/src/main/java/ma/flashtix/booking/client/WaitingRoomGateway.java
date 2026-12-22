package ma.flashtix.booking.client;

/** Ce dont Booking a besoin chez Waiting-room. */
public interface WaitingRoomGateway {

    /** Le jeton d'entrée ({@code null} si absent) autorise-t-il le client courant à réserver ? */
    boolean isAdmitted(String entryToken, Long eventId);
}
