package ma.flashtix.catalog.web;

import jakarta.validation.Valid;
import java.util.List;
import ma.flashtix.catalog.domain.OrganizerStatus;
import ma.flashtix.catalog.service.OrganizerService;
import ma.flashtix.catalog.web.dto.OrganizerRequest;
import ma.flashtix.catalog.web.dto.OrganizerResponse;
import ma.flashtix.catalog.web.dto.ReasonRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** {@code /me} : l'organisateur connecté ; le reste est réservé aux administrateurs (voir SecurityConfig). */
@RestController
@RequestMapping("/api/organizers")
public class OrganizerController {

    private final OrganizerService organizers;

    public OrganizerController(OrganizerService organizers) {
        this.organizers = organizers;
    }

    @PutMapping("/me")
    public OrganizerResponse apply(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody OrganizerRequest request) {
        return organizers.apply(jwt.getSubject(), jwt.getClaimAsString("email"), request.companyName());
    }

    @GetMapping("/me")
    public OrganizerResponse findMe(@AuthenticationPrincipal Jwt jwt) {
        return organizers.find(jwt.getSubject());
    }

    @GetMapping
    public List<OrganizerResponse> findByStatus(@RequestParam(defaultValue = "EN_ATTENTE") OrganizerStatus status) {
        return organizers.findByStatus(status);
    }

    @PostMapping("/{id}/approve")
    public OrganizerResponse approve(@PathVariable String id) {
        return organizers.approve(id);
    }

    @PostMapping("/{id}/reject")
    public OrganizerResponse reject(@PathVariable String id, @Valid @RequestBody ReasonRequest request) {
        return organizers.reject(id, request.reason());
    }
}
