package com.careertrack.career.application;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DashboardService {

    static final int UPCOMING_DAYS = 14;
    static final int UPCOMING_LIMIT = 5;
    static final int ACTIVITY_LIMIT = 6;

    /** Statuses of an application that was actually sent (see ResponseRate). */
    static final Set<ApplicationStatus> SENT = EnumSet.of(
            ApplicationStatus.APPLIED, ApplicationStatus.IN_PROCESS, ApplicationStatus.OFFER,
            ApplicationStatus.ACCEPTED, ApplicationStatus.REJECTED);

    private final JobApplicationRepository applications;
    private final DashboardRepository dashboard;
    private final Clock clock;

    @Transactional(readOnly = true)
    public DashboardResponse overview(UUID owner) {
        Map<ApplicationStatus, Long> active = counts(applications.countActiveByStatus(owner));
        Map<ApplicationStatus, Long> all = counts(applications.countAllByStatus(owner));

        List<DashboardResponse.StatusCount> pipeline = java.util.Arrays.stream(ApplicationStatus.values())
                .map(s -> new DashboardResponse.StatusCount(s, active.get(s)))
                .toList();
        long activeTotal = active.values().stream().mapToLong(Long::longValue).sum();

        long sent = SENT.stream().mapToLong(all::get).sum();
        long responded = sent - all.get(ApplicationStatus.APPLIED);
        Double rate = sent == 0 ? null : (double) responded / sent;

        Instant now = clock.instant();
        Instant until = now.plus(Duration.ofDays(UPCOMING_DAYS));
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);

        return new DashboardResponse(
                pipeline,
                activeTotal,
                active.get(ApplicationStatus.APPLIED) + active.get(ApplicationStatus.IN_PROCESS),
                active.get(ApplicationStatus.OFFER),
                applications.countAppliedSince(owner, today.minusDays(6)),
                new DashboardResponse.ResponseRate(sent, responded, rate),
                dashboard.upcoming(owner, now, until, PageRequest.of(0, UPCOMING_LIMIT)),
                dashboard.countUpcoming(owner, now, until),
                UPCOMING_DAYS,
                dashboard.recentActivity(owner, PageRequest.of(0, ACTIVITY_LIMIT))
        );
    }

    private static Map<ApplicationStatus, Long> counts(List<JobApplicationRepository.StatusCount> rows) {
        Map<ApplicationStatus, Long> map = new EnumMap<>(ApplicationStatus.class);
        for (ApplicationStatus s : ApplicationStatus.values()) {
            map.put(s, 0L);
        }
        rows.forEach(r -> map.put(r.getStatus(), r.getTotal()));
        return map;
    }
}
