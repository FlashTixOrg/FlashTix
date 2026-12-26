package ma.flashtix.catalog.service;

import java.util.List;
import java.util.function.Consumer;
import ma.flashtix.catalog.domain.Organizer;
import ma.flashtix.catalog.domain.OrganizerRepository;
import ma.flashtix.catalog.domain.OrganizerStatus;
import ma.flashtix.catalog.web.dto.OrganizerResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class OrganizerService {

    private final OrganizerRepository organizers;

    public OrganizerService(OrganizerRepository organizers) {
        this.organizers = organizers;
    }

    public OrganizerResponse apply(String id, String email, String companyName) {
        Organizer organizer = organizers.findById(id).orElseGet(() -> new Organizer(id));
        organizer.apply(companyName.trim(), email);
        return OrganizerResponse.of(organizers.save(organizer));
    }

    @Transactional(readOnly = true)
    public OrganizerResponse find(String id) {
        return OrganizerResponse.of(existing(id));
    }

    @Transactional(readOnly = true)
    public List<OrganizerResponse> findByStatus(OrganizerStatus status) {
        return organizers.findByStatusOrderByCompanyName(status).stream().map(OrganizerResponse::of).toList();
    }

    public OrganizerResponse approve(String id) {
        return change(id, Organizer::approve);
    }

    public OrganizerResponse reject(String id, String reason) {
        return change(id, organizer -> organizer.reject(reason));
    }

    private OrganizerResponse change(String id, Consumer<Organizer> decision) {
        Organizer organizer = existing(id);
        decision.accept(organizer);
        return OrganizerResponse.of(organizer);
    }

    private Organizer existing(String id) {
        return organizers.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Compte organisateur introuvable"));
    }
}
