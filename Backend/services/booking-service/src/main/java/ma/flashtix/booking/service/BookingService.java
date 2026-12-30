package ma.flashtix.booking.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import ma.flashtix.booking.client.CatalogClient;
import ma.flashtix.booking.client.InventoryGateway;
import ma.flashtix.booking.client.PaymentGateway;
import ma.flashtix.booking.client.PaymentGateway.PaymentRequest;
import ma.flashtix.booking.client.WaitingRoomGateway;
import ma.flashtix.booking.domain.Booking;
import ma.flashtix.booking.domain.BookingRepository;
import ma.flashtix.booking.domain.BookingStatus;
import ma.flashtix.booking.domain.EventSnapshot;
import ma.flashtix.booking.domain.PaymentOutcome;
import ma.flashtix.booking.web.dto.BookingResponse;
import ma.flashtix.booking.web.dto.CreateBookingRequest;
import ma.flashtix.booking.web.dto.PaymentResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);
    private static final int MAX_KEY_LENGTH = 100;
    private static final String NOT_PAYABLE = "Commande expirée ou non payable, réservez à nouveau";

    private final BookingRepository bookings;
    private final CatalogClient catalog;
    private final WaitingRoomGateway waitingRoom;
    private final InventoryGateway inventory;
    private final PaymentGateway payment;
    private final TicketLimitLock limitLock;
    private final TransactionTemplate transaction;
    private final Duration ticketValidity;

    public BookingService(BookingRepository bookings, CatalogClient catalog, WaitingRoomGateway waitingRoom,
                          InventoryGateway inventory, PaymentGateway payment, TicketLimitLock limitLock,
                          TransactionTemplate transaction,
                          @Value("${booking.ticket-validity:4h}") Duration ticketValidity) {
        this.bookings = bookings;
        this.catalog = catalog;
        this.waitingRoom = waitingRoom;
        this.inventory = inventory;
        this.payment = payment;
        this.limitLock = limitLock;
        this.transaction = transaction;
        this.ticketValidity = ticketValidity;
    }

    /** Prix officiel, ventes ouvertes, jeton d'entrée, plafond de 4 billets, verrou des places, puis enregistrement. */
    public BookingResponse create(Client client, CreateBookingRequest request) {
        if (request.eventId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "eventId est obligatoire");
        }
        if (client.email() == null || client.email().isBlank()) {
            // Sans email, Notification ignorerait tous les messages de cette commande
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Votre compte n'a pas d'adresse email");
        }
        Map<String, Object> catalogEvent = catalog.getEvent(request.eventId());
        EventSnapshot event = snapshot(request, catalogEvent);
        if (event.isOver(LocalDateTime.now(), ticketValidity)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cet événement est terminé");
        }
        requireSalesOpen(catalogEvent);
        // La salle d'attente ne concerne que les ventes flash ; dans le doute, le jeton est exigé
        boolean flashSale = !Boolean.FALSE.equals(catalogEvent.get("flashSale"));
        if (flashSale && !waitingRoom.isAdmitted(request.entryToken(), request.eventId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Jeton d'entrée invalide ou expiré");
        }

        AtomicReference<Long> heldBookingId = new AtomicReference<>();
        BookingResponse created;
        try {
            created = transaction.execute(tx -> {
                LocalDateTime now = LocalDateTime.now();
                Booking booking = newBooking(client, request, event, now);

                limitLock.acquire(client.id(), request.eventId());
                long alreadyTaken = bookings.countActiveTickets(client.id(), request.eventId(), now);
                if (alreadyTaken + booking.getQuantity() > Booking.MAX_TICKETS) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Maximum " + Booking.MAX_TICKETS + " billets par client et par événement");
                }

                bookings.save(booking); // attribue l'identifiant ; l'INSERT n'a lieu qu'au commit
                if (!inventory.hold(booking.getId(), booking.getEventId(), booking.getQuantity(), booking.getSeats(),
                        booking.getCategoryCode())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Place déjà prise, choisissez-en une autre");
                }
                heldBookingId.set(booking.getId());
                return response(booking);
            });
        } catch (RuntimeException e) {
            if (heldBookingId.get() != null) { // places verrouillées mais commande non enregistrée
                releaseSeats(heldBookingId.get());
            }
            throw e;
        }
        if (flashSale) { // un passage dans la file = une réservation
            waitingRoom.endTurn(request.eventId());
        }
        return created;
    }

    @Transactional(readOnly = true)
    public List<BookingResponse> findMine(Client client) {
        return bookings.findByClientIdOrderByCreatedAtDesc(client.id()).stream().map(this::response).toList();
    }

    @Transactional(readOnly = true)
    public BookingResponse findOne(Client client, Long id) {
        return response(owned(client, id));
    }

    public BookingResponse cancel(Client client, Long id) {
        BookingResponse cancelled = transaction.execute(tx -> {
            Booking booking = owned(client, id);
            if (booking.isPaymentStarted()) { // le client a peut-être déjà été débité
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Un paiement est en cours, la commande ne peut plus être annulée");
            }
            if (!booking.cancel()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Seule une commande en attente de paiement peut être annulée");
            }
            return response(booking);
        });
        releaseSeats(id);
        return cancelled;
    }

    /**
     * Paie la commande. Double clic, nouvel envoi ou second onglet : Payment reçoit toujours la
     * même clé pour une commande donnée, donc un seul débit.
     */
    public PaymentResponse pay(Client client, Long id, String idempotencyKey) {
        if (idempotencyKey.isBlank() || idempotencyKey.length() > MAX_KEY_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Clé d'idempotence invalide");
        }
        PaymentStart start = startPayment(client, id, idempotencyKey);
        if (start.outcome() != null) {
            return new PaymentResponse(id, start.outcome(), start.request().amount());
        }

        if (!inventory.keepForPayment(id)) { // jamais de débit pour des places déjà rendues
            throw new ResponseStatusException(HttpStatus.CONFLICT, NOT_PAYABLE);
        }
        // Hors transaction : on ne garde pas la ligne verrouillée pendant l'appel réseau
        PaymentOutcome outcome;
        try {
            outcome = payment.pay(start.request());
        } catch (RuntimeException e) {
            log.warn("Payment n'a pas répondu pour la commande {}", id, e);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Paiement indisponible, réessayez", e);
        }
        transaction.executeWithoutResult(tx -> bookings.recordPayment(id, outcome));
        return new PaymentResponse(id, outcome, start.request().amount());
    }

    /** Enregistre la clé AVANT l'appel, pour qu'un essai interrompu soit repris avec la même. */
    private PaymentStart startPayment(Client client, Long id, String idempotencyKey) {
        try {
            return transaction.execute(tx -> {
                Booking b = locked(client, id);
                PaymentOutcome known = b.getStatus() == BookingStatus.CONFIRMED
                        ? PaymentOutcome.ACCEPTED : b.getPaymentOutcome();
                if (known == null && !b.isPayable(LocalDateTime.now())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, NOT_PAYABLE);
                }
                String key = b.startPayment(idempotencyKey);
                bookings.flush();
                return new PaymentStart(known, paymentRequest(b, key, false));
            });
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Clé d'idempotence déjà utilisée pour une autre commande", e);
        }
    }

    /**
     * Payment n'avait pas répondu et le délai est passé. Il renvoie le résultat s'il a débité le client, sinon
     * il refuse définitivement : la commande n'est jamais fermée alors qu'un débit reste possible.
     */
    void settleUnansweredPayment(Long id) {
        PaymentRequest request = transaction.execute(tx -> bookings.findById(id)
                .map(b -> paymentRequest(b, b.getPaymentKey(), true)).orElseThrow());
        PaymentOutcome outcome = payment.pay(request);
        transaction.executeWithoutResult(tx -> bookings.recordPayment(id, outcome));
    }

    private static PaymentRequest paymentRequest(Booking b, String key, boolean resultOnly) {
        return new PaymentRequest(key, b.getId(), b.getClientId(), b.getClientEmail(), b.getClientName(),
                b.getEventId(), b.getEventTitle(), b.getEventDate(), b.getEventCity(), b.getQuantity(), b.getSeats(),
                b.getCategoryName(), b.getTotalAmount(), resultOnly);
    }

    /** @param outcome résultat déjà connu, ou null s'il faut appeler Payment */
    private record PaymentStart(PaymentOutcome outcome, PaymentRequest request) {
    }

    private Booking locked(Client client, Long id) {
        return bookings.lockByIdAndClientId(id, client.id()).orElseThrow(BookingService::notFound);
    }

    private Booking owned(Client client, Long id) {
        return bookings.findByIdAndClientId(id, client.id())
                .orElseThrow(BookingService::notFound);
    }

    /** 404 et non 403 : on ne révèle pas qu'une commande d'un autre client existe. */
    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Commande introuvable");
    }

    private static Booking newBooking(Client client, CreateBookingRequest request, EventSnapshot event,
                                      LocalDateTime now) {
        try {
            return new Booking(client.id(), client.email(), client.name(), event, request.quantity(),
                    request.seats(), now);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
    }

    /** CatalogClient répond sans prix quand l'événement est introuvable ou le catalogue indisponible. */
    private static EventSnapshot snapshot(CreateBookingRequest request, Map<String, Object> event) {
        Map<?, ?> category = category(request.category(), event);
        Object price = category != null ? category.get("price") : event == null ? null : event.get("price");
        if (!(price instanceof Number)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Événement introuvable ou catalogue indisponible");
        }
        return new EventSnapshot(request.eventId(), (String) event.get("title"), eventDate(event),
                (String) event.get("city"), new BigDecimal(price.toString()),
                category == null ? null : (String) category.get("code"),
                category == null ? null : (String) category.get("name"));
    }

    /**
     * Catégorie demandée, ou l'unique catégorie de l'événement si le client n'en précise pas.
     *
     * @return null si le catalogue n'en donne aucune : le prix est alors celui de l'événement
     */
    private static Map<?, ?> category(String code, Map<String, Object> event) {
        if (event == null || !(event.get("ticketCategories") instanceof List<?> categories) || categories.isEmpty()) {
            return null;
        }
        if (code == null && categories.size() > 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choisissez une catégorie de billets");
        }
        return categories.stream()
                .map(c -> (Map<?, ?>) c)
                .filter(c -> code == null || code.equals(c.get("code")))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Catégorie de billets inconnue"));
    }

    /**
     * COMPLET passe aussi : Catalog a jusqu'à 30 s de retard sur les places libérées, c'est Inventory qui
     * accepte ou refuse. Un statut absent est refusé.
     */
    private static void requireSalesOpen(Map<String, Object> event) {
        Object status = event.get("status");
        if (!"VENTES_OUVERTES".equals(status) && !"COMPLET".equals(status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Les ventes ne sont pas ouvertes");
        }
    }

    /** Une date absente ou illisible n'empêche pas de réserver. */
    private static LocalDateTime eventDate(Map<String, Object> event) {
        Object date = event.get("eventDate");
        try {
            return date == null ? null : LocalDateTime.parse(date.toString());
        } catch (DateTimeParseException e) {
            log.warn("Date illisible pour l'événement {} : {}", event.get("id"), date);
            return null;
        }
    }

    private BookingResponse response(Booking booking) {
        return BookingResponse.of(booking, booking.isTicketUsable(LocalDateTime.now(), ticketValidity));
    }

    /** Un échec n'est pas grave : le verrou expire tout seul au bout de 5 minutes. */
    private void releaseSeats(Long bookingId) {
        try {
            inventory.release(bookingId);
        } catch (RuntimeException e) {
            log.warn("Places de la commande {} non libérées, elles le seront à l'expiration du verrou", bookingId, e);
        }
    }
}
