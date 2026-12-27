package ma.flashtix.catalog.web.dto;

import ma.flashtix.catalog.domain.Organizer;
import ma.flashtix.catalog.domain.OrganizerStatus;

public record OrganizerResponse(String id, String companyName, String email, OrganizerStatus status, String reason) {

    public static OrganizerResponse of(Organizer o) {
        return new OrganizerResponse(o.getId(), o.getCompanyName(), o.getEmail(), o.getStatus(), o.getReason());
    }
}
