package ma.flashtix.catalog.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record OrganizerRequest(@NotBlank @Size(max = 200) String companyName) {
}
