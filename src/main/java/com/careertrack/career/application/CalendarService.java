package com.careertrack.career.application;

import com.careertrack.career.common.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CalendarService {

    /** A month view with whole weeks is 42 days, plus room for clock changes. */
    static final Duration MAX_RANGE = Duration.ofDays(45);
    static final int MAX_ITEMS = 500;

    private static final Instant EARLIEST = Instant.parse("2000-01-01T00:00:00Z");
    private static final Instant LATEST = Instant.parse("2100-01-01T00:00:00Z");

    private final DashboardRepository dashboard;

    /** {@code from} is included, {@code until} is not. The caller picks the range in its own time zone. */
    @Transactional(readOnly = true)
    public CalendarResponse between(UUID owner, Instant from, Instant until) {
        if (from.isBefore(EARLIEST) || until.isAfter(LATEST) || !from.isBefore(until)
                || Duration.between(from, until).compareTo(MAX_RANGE) > 0) {
            throw ApiException.badRequest("Invalid calendar range");
        }
        List<DashboardResponse.UpcomingStep> found =
                dashboard.scheduled(owner, from, until, PageRequest.of(0, MAX_ITEMS + 1));
        boolean truncated = found.size() > MAX_ITEMS;
        return new CalendarResponse(truncated ? found.subList(0, MAX_ITEMS) : found, truncated);
    }
}
