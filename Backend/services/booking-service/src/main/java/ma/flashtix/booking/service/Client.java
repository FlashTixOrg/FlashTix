package ma.flashtix.booking.service;

/** Client connecté, toujours lu dans le JWT (jamais dans la requête). */
public record Client(String id, String email, String name) {
}
