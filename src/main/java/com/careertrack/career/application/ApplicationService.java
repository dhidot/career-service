package com.careertrack.career.application;

import com.careertrack.career.common.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Business rules for applications. Every operation:
 * <ul>
 *   <li>loads the record scoped to the caller (other users' records are 404),</li>
 *   <li>checks the client's {@code version} (stale → 409),</li>
 *   <li>writes the change and its timeline event in one transaction.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class ApplicationService {

    /** Allows for the user's timezone being ahead of UTC. */
    static final int MAX_DAYS_APPLIED_IN_FUTURE = 1;

    private final JobApplicationRepository applications;
    private final ApplicationEventRepository events;
    private final ApplicationStepRepository steps;
    private final ApplicationStepService stepService;
    private final Clock clock;

    static final Sort NEWEST_ACTIVITY = Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.desc("id"));

    @Transactional(readOnly = true)
    public Page<JobApplication> list(UUID owner, boolean archived, ApplicationStatus status,
                                     String query, Pageable pageable) {
        Specification<JobApplication> spec = JobApplicationRepository.ownedBy(owner)
                .and(JobApplicationRepository.archived(archived));
        if (status != null) {
            spec = spec.and(JobApplicationRepository.withStatus(status));
        }
        if (query != null && !query.isBlank()) {
            spec = spec.and(JobApplicationRepository.matching(query.trim()));
        }
        return applications.findAll(spec, pageable);
    }

    /**
     * Step summaries for a set of applications (one page or one board),
     * loaded with a single query instead of one per card.
     */
    @Transactional(readOnly = true)
    public Map<UUID, StepProgress> progressOf(UUID owner, List<JobApplication> page) {
        if (page.isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = page.stream().map(JobApplication::getId).toList();
        Map<UUID, List<ApplicationStep>> byApplication = steps
                .findByApplicationIdInAndOwnerUserIdOrderByApplicationIdAscPositionAsc(ids, owner)
                .stream()
                .collect(Collectors.groupingBy(ApplicationStep::getApplicationId));
        Map<UUID, StepProgress> result = new java.util.HashMap<>();
        byApplication.forEach((id, list) -> result.put(id, StepProgress.of(list)));
        return result;
    }

    /**
     * Board of active applications: totals per status from one grouped
     * count, then the newest {@code perColumn} cards of each non-empty
     * status, then all their step summaries in one query.
     */
    @Transactional(readOnly = true)
    public BoardResponse board(UUID owner, int perColumn) {
        Map<ApplicationStatus, Long> totals = new EnumMap<>(ApplicationStatus.class);
        for (JobApplicationRepository.StatusCount c : applications.countActiveByStatus(owner)) {
            totals.put(c.getStatus(), c.getTotal());
        }

        Map<ApplicationStatus, List<JobApplication>> cards = new EnumMap<>(ApplicationStatus.class);
        PageRequest firstPage = PageRequest.of(0, perColumn, NEWEST_ACTIVITY);
        for (ApplicationStatus status : totals.keySet()) {
            Specification<JobApplication> spec = JobApplicationRepository.ownedBy(owner)
                    .and(JobApplicationRepository.archived(false))
                    .and(JobApplicationRepository.withStatus(status));
            cards.put(status, applications.findAll(spec, firstPage).getContent());
        }

        Map<UUID, StepProgress> progress = progressOf(owner,
                cards.values().stream().flatMap(List::stream).toList());

        List<BoardResponse.Column> columns = new java.util.ArrayList<>();
        for (ApplicationStatus status : ApplicationStatus.values()) {
            List<ApplicationSummary> items = cards.getOrDefault(status, List.of()).stream()
                    .map(a -> ApplicationSummary.from(a, progress.get(a.getId())))
                    .toList();
            columns.add(new BoardResponse.Column(status, totals.getOrDefault(status, 0L), items));
        }
        return new BoardResponse(perColumn, columns);
    }

    @Transactional(readOnly = true)
    public JobApplication get(UUID owner, UUID id) {
        return load(owner, id);
    }

    @Transactional
    public JobApplication create(UUID owner, ApplicationRequests.Create request) {
        ApplicationDetails details = request.details();
        checkAppliedAt(details.appliedAt());

        ApplicationStatus status = request.status() != null ? request.status() : ApplicationStatus.WISHLIST;
        Instant now = clock.instant();

        JobApplication application = applications.save(JobApplication.create(owner, details, status, now));
        events.save(ApplicationEvent.of(application, ApplicationEvent.Type.CREATED, null, status, now));
        if (request.templateId() != null) {
            // Same transaction: an unknown template creates nothing at all.
            stepService.applyTemplate(owner, application.getId(), request.templateId());
        }
        return application;
    }

    @Transactional
    public JobApplication update(UUID owner, UUID id, ApplicationRequests.Update request) {
        JobApplication application = loadForChange(owner, id, request.version());
        ApplicationDetails details = request.details();
        checkAppliedAt(details.appliedAt());

        Instant now = clock.instant();
        if (application.updateDetails(details, now)) {
            events.save(ApplicationEvent.of(application, ApplicationEvent.Type.UPDATED, null, null, now));
        }
        return applications.saveAndFlush(application);
    }

    @Transactional
    public JobApplication changeStatus(UUID owner, UUID id, ApplicationRequests.ChangeStatus request) {
        JobApplication application = loadForChange(owner, id, request.version());
        ApplicationStatus from = application.getStatus();

        Instant now = clock.instant();
        if (application.changeStatus(request.status(), now)) {
            events.save(ApplicationEvent.of(
                    application, ApplicationEvent.Type.STATUS_CHANGED, from, request.status(), now));
        }
        return applications.saveAndFlush(application);
    }

    @Transactional
    public JobApplication setArchived(UUID owner, UUID id, ApplicationRequests.Archive request) {
        JobApplication application = loadForChange(owner, id, request.version());

        Instant now = clock.instant();
        if (application.setArchived(request.archived(), now)) {
            ApplicationEvent.Type type = request.archived()
                    ? ApplicationEvent.Type.ARCHIVED
                    : ApplicationEvent.Type.UNARCHIVED;
            events.save(ApplicationEvent.of(application, type, null, null, now));
        }
        return applications.saveAndFlush(application);
    }

    @Transactional(readOnly = true)
    public List<ApplicationEvent> timeline(UUID owner, UUID id) {
        load(owner, id);
        return events.findByApplicationIdAndOwnerUserIdOrderByOccurredAtDescIdDesc(id, owner);
    }

    // ------------------------------------------------------------------

    private JobApplication load(UUID owner, UUID id) {
        return applications.findByIdAndOwnerUserId(id, owner).orElseThrow(ApiException::notFound);
    }

    /**
     * The client sends the version it last saw. A different version means
     * someone changed it in the meantime (another tab or device). A race
     * between two requests that both pass this check is still caught by
     * JPA's @Version on flush and also answered with 409.
     */
    private JobApplication loadForChange(UUID owner, UUID id, Long expectedVersion) {
        JobApplication application = load(owner, id);
        if (!Objects.equals(application.getVersion(), expectedVersion)) {
            throw ApiException.staleVersion();
        }
        return application;
    }

    private void checkAppliedAt(LocalDate appliedAt) {
        LocalDate latest = LocalDate.now(clock.withZone(ZoneOffset.UTC)).plusDays(MAX_DAYS_APPLIED_IN_FUTURE);
        if (appliedAt != null && appliedAt.isAfter(latest)) {
            throw ApiException.badRequest("appliedAt cannot be in the future");
        }
    }
}
