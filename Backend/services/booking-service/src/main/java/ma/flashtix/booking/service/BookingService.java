package ma.flashtix.booking.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import ma.flashtix.booking.client.CatalogClient;
import ma.flashtix.booking.client.InventoryGateway;
import ma.flashtix.booking.client.WaitingRoomGateway;
import ma.flashtix.booking.domain.Booking;
import ma.flashtix.booking.domain.BookingRepository;
import ma.flashtix.booking.web.dto.BookingResponse;
import ma.flashtix.booking.web.dto.CreateBookingRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    private final BookingRepository bookings;
    private final CatalogClient catalog;
    private final WaitingRoomGateway waitingRoom;
    private final InventoryGateway inventory;
    private final TicketLimitLock limitLock;
    private final TransactionTemplate transaction;

    public BookingService(BookingRepository bookings, CatalogClient catalog, WaitingRoomGateway waitingRoom,
                          InventoryGateway inventory, TicketLimitLock limitLock, TransactionTemplate transaction) {
        this.bookings = bookings;
        this.catalog = catalog;
        this.waitingRoom = waitingRoom;
        this.inventory = inventory;
        this.limitLock = limitLock;
        this.transaction = transaction;
    }

    /** Jeton d'entrée, prix officiel, plafond de 4 billets, verrou des places, puis enregistrement. */
    public BookingResponse create(Client client, CreateBookingRequest request) {
        if (request.eventId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "eventId est obligatoire");
        }
        if (client.email() == null || client.email().isBlank()) {
            // Sans email, Notification ignorerait tous les messages de cette commande
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Votre compte n'a pas d'adresse email");
        }
        if (!waitingRoom.isAdmitted(request.entryToken(), request.eventId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Jeton d'entrée invalide ou expiré");
        }
        Map<String, Object> event = catalog.getEvent(request.eventId());
        BigDecimal unitPrice = officialPrice(event);

        AtomicReference<Long> heldBookingId = new AtomicReference<>();
        try {
            return transaction.execute(tx -> {
                LocalDateTime now = LocalDateTime.now();
                Booking booking = newBooking(client, request, event, unitPrice, now);

                limitLock.acquire(client.id(), request.eventId());
                long alreadyTaken = bookings.countActiveTickets(client.id(), request.eventId(), now);
                if (alreadyTaken + booking.getQuantity() > Booking.MAX_TICKETS) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Maximum " + Booking.MAX_TICKETS + " billets par client et par événement");
                }

                bookings.save(booking); // attribue l'identifiant ; l'INSERT n'a lieu qu'au commit
                if (!inventory.hold(booking.getId(), booking.getEventId(), booking.getQuantity(), booking.getSeats())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Place déjà prise, choisissez-en une autre");
                }
                heldBookingId.set(booking.getId());
                return BookingResponse.of(booking);
            });
        } catch (RuntimeException e) {
            if (heldBookingId.get() != null) { // places verrouillées mais commande non enregistrée
                releaseSeats(heldBookingId.get());
            }
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public List<BookingResponse> findMine(Client client) {
        return bookings.findByClientIdOrderByCreatedAtDesc(client.id()).stream().map(BookingResponse::of).toList();
    }

    @Transactional(readOnly = true)
    public BookingResponse findOne(Client client, Long id) {
        return BookingResponse.of(owned(client, id));
    }

    public BookingResponse cancel(Client client, Long id) {
        BookingResponse cancelled = transaction.execute(tx -> {
            Booking booking = owned(client, id);
            if (!booking.cancel()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Seule une commande en attente de paiement peut être annulée");
            }
            return BookingResponse.of(booking);
        });
        releaseSeats(id);
        return cancelled;
    }

    /** 404 et non 403 : on ne révèle pas qu'une commande d'un autre client existe. */
    private Booking owned(Client client, Long id) {
        return bookings.findByIdAndClientId(id, client.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Commande introuvable"));
    }

    private static Booking newBooking(Client client, CreateBookingRequest request, Map<String, Object> event,
                                      BigDecimal unitPrice, LocalDateTime now) {
        try {
            return new Booking(client.id(), client.email(), client.name(), request.eventId(),
                    (String) event.get("title"), request.quantity(), request.seats(), unitPrice, now);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
    }

    /** CatalogClient répond sans prix quand l'événement est introuvable ou le catalogue indisponible. */
    private static BigDecimal officialPrice(Map<String, Object> event) {
        if (event == null || !(event.get("price") instanceof Number price)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Événement introuvable ou catalogue indisponible");
        }
        return new BigDecimal(price.toString());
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
