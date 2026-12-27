package ma.flashtix.catalog.web.dto;

import java.util.List;

/** @param page numéro de page, à partir de 0 */
public record EventPage(List<EventSummary> events, int page, int totalPages, long totalEvents) {
}
