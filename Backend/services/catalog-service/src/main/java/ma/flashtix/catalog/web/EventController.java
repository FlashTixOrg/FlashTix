package ma.flashtix.catalog.web;

import ma.flashtix.catalog.web.dto.EventSummary;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import ma.flashtix.catalog.client.BookingClient.Sales;
import ma.flashtix.catalog.service.EventSearch;
import ma.flashtix.catalog.service.EventService;
import ma.flashtix.catalog.web.dto.EventDetail;
import ma.flashtix.catalog.web.dto.EventPage;
import ma.flashtix.catalog.web.dto.EventRequest;
import ma.flashtix.catalog.web.dto.ReasonRequest;
import ma.flashtix.catalog.web.dto.SearchFilter;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Les rôles sont vérifiés dans SecurityConfig. */
@RestController
@RequestMapping("/api/events")
public class EventController {

    private final EventService events;
    private final EventSearch search;

    public EventController(EventService events, EventSearch search) {
        this.events = events;
        this.search = search;
    }

    // --- Public ---

    @GetMapping
    public EventPage search(SearchFilter filter) {
        return search.search(filter);
    }

    @GetMapping("/featured")
    public List<EventSummary> featured() {
        return events.featured();
    }

    @GetMapping("/{id}")
    public EventDetail find(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        return events.find(id, jwt == null ? null : jwt.getSubject(), request.isUserInRole("ADMIN"));
    }

    // --- Organisateur ---

    @GetMapping("/mine/sales")
    public List<Sales> sales(@AuthenticationPrincipal Jwt jwt) {
        return events.sales(jwt.getSubject());
    }

    @GetMapping("/mine")
    public List<EventDetail> findMine(@AuthenticationPrincipal Jwt jwt) {
        return events.findMine(jwt.getSubject());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EventDetail create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody EventRequest request) {
        return events.create(jwt.getSubject(), request);
    }

    @PutMapping("/{id}")
    public EventDetail update(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                              @Valid @RequestBody EventRequest request) {
        return events.update(jwt.getSubject(), id, request);
    }

    @PostMapping("/{id}/submit")
    public EventDetail submit(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return events.submit(jwt.getSubject(), id);
    }

    // --- Administrateur ---

    @GetMapping("/pending")
    public List<EventDetail> findPending() {
        return events.findPending();
    }

    @PostMapping("/{id}/approve")
    public EventDetail approve(@PathVariable Long id) {
        return events.approve(id);
    }

    @PostMapping("/{id}/reject")
    public EventDetail reject(@PathVariable Long id, @Valid @RequestBody ReasonRequest request) {
        return events.reject(id, request.reason());
    }

    @PostMapping("/{id}/suspend")
    public EventDetail suspend(@PathVariable Long id, @Valid @RequestBody ReasonRequest request) {
        return events.suspend(id, request.reason());
    }

    @PostMapping("/{id}/resume")
    public EventDetail resume(@PathVariable Long id) {
        return events.resume(id);
    }

    @PostMapping("/{id}/cancel")
    public EventDetail cancel(@PathVariable Long id) {
        return events.cancel(id);
    }
}
