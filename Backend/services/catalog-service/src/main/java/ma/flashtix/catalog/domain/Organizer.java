package ma.flashtix.catalog.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Compte organisateur, validé par un administrateur avant de pouvoir créer des événements. */
@Entity
@Table(name = "organizers")
public class Organizer {

    /** {@code sub} du jeton Keycloak. */
    @Id
    private String id;
    private String companyName;
    private String email;
    @Enumerated(EnumType.STRING)
    private OrganizerStatus status;
    private String reason;

    protected Organizer() {
    }

    public Organizer(String id) {
        this.id = id;
    }

    /** Première demande, ou nouvelle demande après un refus. Un compte validé le reste. */
    public void apply(String companyName, String email) {
        this.companyName = companyName;
        this.email = email;
        if (status != OrganizerStatus.VALIDE) {
            status = OrganizerStatus.EN_ATTENTE;
            reason = null;
        }
    }

    public void approve() {
        status = OrganizerStatus.VALIDE;
        reason = null;
    }

    public void reject(String reason) {
        status = OrganizerStatus.REFUSE;
        this.reason = reason;
    }

    public String getId() { return id; }
    public String getCompanyName() { return companyName; }
    public String getEmail() { return email; }
    public OrganizerStatus getStatus() { return status; }
    public String getReason() { return reason; }
}
