package com.careertrack.career.application;

import com.careertrack.career.common.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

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
    private final Clock clock;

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
