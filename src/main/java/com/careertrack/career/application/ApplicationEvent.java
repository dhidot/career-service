package com.careertrack.career.application;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** One immutable entry in an application's timeline. */
@Entity
@Table(name = "application_events")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApplicationEvent {

    public enum Type {
        CREATED,
        UPDATED,
        STATUS_CHANGED,
        ARCHIVED,
        UNARCHIVED,
        STEP_ADDED,
        STEP_UPDATED,
        STEP_STATE_CHANGED,
        STEP_REMOVED,
        STEPS_REORDERED
    }

    @Id
    private UUID id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private UUID applicationId;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private UUID ownerUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 32, updatable = false)
    private Type type;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 16, updatable = false)
    private ApplicationStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", length = 16, updatable = false)
    private ApplicationStatus toStatus;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "step_id", updatable = false)
    private UUID stepId;

    /** Snapshot: stays readable after the step is renamed or removed. */
    @Column(name = "step_name", length = 100, updatable = false)
    private String stepName;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_step_state", length = 16, updatable = false)
    private StepState fromStepState;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_step_state", length = 16, updatable = false)
    private StepState toStepState;

    static ApplicationEvent of(JobApplication application, Type type,
                               ApplicationStatus from, ApplicationStatus to, Instant at) {
        ApplicationEvent e = new ApplicationEvent();
        e.id = UUID.randomUUID();
        e.applicationId = application.getId();
        e.ownerUserId = application.getOwnerUserId();
        e.type = type;
        e.fromStatus = from;
        e.toStatus = to;
        e.occurredAt = at;
        return e;
    }

    static ApplicationEvent ofStep(JobApplication application, Type type, ApplicationStep step,
                                   StepState from, StepState to, Instant at) {
        ApplicationEvent e = of(application, type, null, null, at);
        if (step != null) {
            e.stepId = step.getId();
            e.stepName = step.getName();
        }
        e.fromStepState = from;
        e.toStepState = to;
        return e;
    }
}
