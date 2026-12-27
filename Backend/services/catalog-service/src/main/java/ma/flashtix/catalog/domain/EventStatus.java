package ma.flashtix.catalog.domain;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

public enum EventStatus {
    /** Seul état modifiable par l'organisateur. */
    BROUILLON,
    EN_ATTENTE,
    PUBLIE,
    VENTES_OUVERTES,
    COMPLET,
    SUSPENDU,
    TERMINE,
    ANNULE;

    /** Statuts visibles par tout le monde dans le catalogue. */
    public static final Set<EventStatus> VISIBLE =
            Collections.unmodifiableSet(EnumSet.of(PUBLIE, VENTES_OUVERTES, COMPLET));

    /** L'événement a été publié et n'est ni terminé ni annulé. */
    public static final Set<EventStatus> ACTIVE =
            Collections.unmodifiableSet(EnumSet.of(PUBLIE, VENTES_OUVERTES, COMPLET, SUSPENDU));
}
