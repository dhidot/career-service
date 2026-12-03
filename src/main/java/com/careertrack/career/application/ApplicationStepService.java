package com.careertrack.career.application;

import com.careertrack.career.common.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Custom steps of an application. Every change:
 * <ul>
 *   <li>locks the parent application row (owner-scoped; others get 404),
 *       so concurrent step requests on one application are serialised,</li>
 *   <li>writes the change and its timeline event in one transaction,</li>
 *   <li>marks the application as recently active without bumping its
 *       version (the main status is never changed here).</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class ApplicationStepService {

    public static final int MAX_STEPS = 30;

    private final JobApplicationRepository applications;
    private final ApplicationStepRepository steps;
    private final ApplicationEventRepository events;
    private final StepTemplateRepository templates;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<ApplicationStep> list(UUID owner, UUID applicationId) {
        applications.findByIdAndOwnerUserId(applicationId, owner).orElseThrow(ApiException::notFound);
        return steps.findByApplicationIdAndOwnerUserIdOrderByPositionAsc(applicationId, owner);
    }

    @Transactional
    public ApplicationStep add(UUID owner, UUID applicationId, StepRequests.Create request) {
        JobApplication application = lock(owner, applicationId);
        List<ApplicationStep> current = steps.findByApplicationIdAndOwnerUserIdOrderByPositionAsc(applicationId, owner);
        if (current.size() >= MAX_STEPS) {
            throw ApiException.badRequest("An application can have at most " + MAX_STEPS + " steps");
        }

        int position = current.isEmpty() ? 0 : current.getLast().getPosition() + 1;
        Instant now = clock.instant();
        ApplicationStep step = steps.save(ApplicationStep.create(application, position, request.details(), now));

        events.save(ApplicationEvent.ofStep(application, ApplicationEvent.Type.STEP_ADDED, step,
                null, step.getState(), now));
        applications.touch(applicationId, now);
        return step;
    }

    /**
     * Appends a copy of the template's steps, all or nothing. Later changes
     * to the template do not reach this application.
     */
    @Transactional
    public List<ApplicationStep> applyTemplate(UUID owner, UUID applicationId, UUID templateId) {
        JobApplication application = lock(owner, applicationId);
        StepTemplate template = templates.findByIdAndOwnerUserId(templateId, owner)
                .orElseThrow(ApiException::templateNotFound);
        List<ApplicationStep> current = steps.findByApplicationIdAndOwnerUserIdOrderByPositionAsc(applicationId, owner);
        List<String> names = template.getStepNames();
        if (current.size() + names.size() > MAX_STEPS) {
            throw ApiException.badRequest("An application can have at most " + MAX_STEPS + " steps");
        }

        int position = current.isEmpty() ? 0 : current.getLast().getPosition() + 1;
        Instant now = clock.instant();
        for (int i = 0; i < names.size(); i++) {
            ApplicationStep.Details details =
                    new ApplicationStep.Details(names.get(i), StepState.PENDING, null, null, null);
            ApplicationStep step = steps.save(ApplicationStep.create(application, position + i, details, now));
            // One microsecond apart, so the timeline keeps the template's order.
            events.save(ApplicationEvent.ofStep(application, ApplicationEvent.Type.STEP_ADDED, step,
                    null, StepState.PENDING, now.plusNanos((i + 1) * 1_000L)));
        }
        applications.touch(applicationId, now);
        return steps.findByApplicationIdAndOwnerUserIdOrderByPositionAsc(applicationId, owner);
    }

    @Transactional
    public ApplicationStep update(UUID owner, UUID applicationId, UUID stepId, StepRequests.Update request) {
        JobApplication application = lock(owner, applicationId);
        ApplicationStep step = loadForChange(owner, applicationId, stepId, request.version());

        ApplicationStep.Details details = request.details();
        StepState from = step.getState();
        boolean otherChanged = step.otherFieldsDiffer(details);
        Instant now = clock.instant();

        if (step.update(details, now)) {
            if (from != details.state()) {
                events.save(ApplicationEvent.ofStep(application, ApplicationEvent.Type.STEP_STATE_CHANGED,
                        step, from, details.state(), now));
            }
            if (otherChanged) {
                events.save(ApplicationEvent.ofStep(application, ApplicationEvent.Type.STEP_UPDATED,
                        step, null, null, now));
            }
            applications.touch(applicationId, now);
        }
        return steps.saveAndFlush(step);
    }

    @Transactional
    public void remove(UUID owner, UUID applicationId, UUID stepId, long version) {
        JobApplication application = lock(owner, applicationId);
        ApplicationStep step = loadForChange(owner, applicationId, stepId, version);

        Instant now = clock.instant();
        events.save(ApplicationEvent.ofStep(application, ApplicationEvent.Type.STEP_REMOVED, step,
                step.getState(), null, now));
        steps.delete(step);
        applications.touch(applicationId, now);
    }

    @Transactional
    public List<ApplicationStep> reorder(UUID owner, UUID applicationId, StepRequests.Reorder request) {
        JobApplication application = lock(owner, applicationId);
        List<ApplicationStep> current = steps.findByApplicationIdAndOwnerUserIdOrderByPositionAsc(applicationId, owner);

        List<UUID> order = request.stepIds();
        Set<UUID> requested = new HashSet<>(order);
        Set<UUID> existing = current.stream().map(ApplicationStep::getId).collect(Collectors.toSet());
        if (requested.size() != order.size()) {
            throw ApiException.badRequest("stepIds contains duplicates");
        }
        if (!requested.equals(existing)) {
            throw ApiException.staleVersion();
        }

        Map<UUID, ApplicationStep> byId = current.stream()
                .collect(Collectors.toMap(ApplicationStep::getId, Function.identity()));
        Instant now = clock.instant();
        boolean changed = false;
        for (int i = 0; i < order.size(); i++) {
            changed |= byId.get(order.get(i)).moveTo(i, now);
        }

        if (changed) {
            events.save(ApplicationEvent.ofStep(application, ApplicationEvent.Type.STEPS_REORDERED, null,
                    null, null, now));
            applications.touch(applicationId, now);
            // The unique (application_id, position) constraint is deferred,
            // so intermediate duplicates during this flush are fine.
            steps.saveAllAndFlush(current);
        }
        return steps.findByApplicationIdAndOwnerUserIdOrderByPositionAsc(applicationId, owner);
    }

    // ------------------------------------------------------------------

    private JobApplication lock(UUID owner, UUID applicationId) {
        return applications.findForUpdate(applicationId, owner).orElseThrow(ApiException::notFound);
    }

    private ApplicationStep loadForChange(UUID owner, UUID applicationId, UUID stepId, Long expectedVersion) {
        ApplicationStep step = steps.findByIdAndApplicationIdAndOwnerUserId(stepId, applicationId, owner)
                .orElseThrow(ApiException::stepNotFound);
        if (!Objects.equals(step.getVersion(), expectedVersion)) {
            throw ApiException.staleVersion();
        }
        return step;
    }
}
