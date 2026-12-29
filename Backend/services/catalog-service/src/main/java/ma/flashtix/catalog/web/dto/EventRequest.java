package ma.flashtix.catalog.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import ma.flashtix.catalog.domain.EventCategory;

public record EventRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 4000) String description,
        @NotNull EventCategory category,
        @NotBlank @Size(max = 100) String city,
        @NotBlank @Size(max = 200) String venue,
        @NotNull @Future LocalDateTime eventDate,
        @NotNull LocalDateTime salesOpenAt,
        boolean flashSale,
        @NotEmpty @Size(max = 20) List<@NotNull @Valid Ticket> ticketCategories) {

    /** Mêmes limites que le plan de stock d'Inventory. */
    public record Ticket(
            @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String code,
            @NotBlank @Size(max = 100) String name,
            @NotNull @Positive @Digits(integer = 8, fraction = 2) BigDecimal price,
            @Min(1) @Max(100_000) int capacity,
            @Size(max = 100_000) List<@NotBlank @Size(max = 255) String> seats) {

        public Ticket {
            seats = seats == null ? List.of() : seats.stream()
                    .map(seat -> seat == null ? null : seat.strip())
                    .toList();
        }
    }
}
