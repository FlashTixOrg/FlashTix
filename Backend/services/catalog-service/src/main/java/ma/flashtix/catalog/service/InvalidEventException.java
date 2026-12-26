package ma.flashtix.catalog.service;

import java.util.Map;

/** Données incohérentes entre elles. {@code errors} : champ -> message. */
public class InvalidEventException extends RuntimeException {

    private final transient Map<String, String> errors;

    public InvalidEventException(Map<String, String> errors) {
        super("Événement invalide");
        this.errors = errors;
    }

    public Map<String, String> getErrors() { return errors; }
}
