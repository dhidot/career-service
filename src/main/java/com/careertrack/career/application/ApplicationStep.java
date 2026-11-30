package com.careertrack.career.application;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One user-defined step of an application, e.g. "Psychotest" or "HR interview". */
@Entity
@Table(name = "application_steps")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApplicationStep {

    @Id
    private UUID id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private UUID applicationId;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private UUID ownerUserId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false)
    private int position;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private StepState state;

    @Column(name = "scheduled_at")
    private Instant scheduledAt;

    @Column(length = 200)
    private String location;

    @Column(length = 2000)
    private String note;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Editable fields, already trimmed/normalised. */
    public record Details(String name, StepState state, Instant scheduledAt, String location, String note) {
    }

    static ApplicationStep create(JobApplication application, int position, Details d, Instant now) {
        ApplicationStep s = new ApplicationStep();
        s.id = UUID.randomUUID();
        s.applicationId = application.getId();
        s.ownerUserId = application.getOwnerUserId();
        s.position = position;
        s.apply(d);
        s.createdAt = now;
        s.updatedAt = now;
        return s;
    }

    Details details() {
        return new Details(name, state, scheduledAt, location, note);
    }

    /** Returns false when nothing changed. */
    boolean update(Details d, Instant now) {
        if (details().equals(d)) {
            return false;
        }
        apply(d);
        updatedAt = now;
        return true;
    }

    /** Returns false when the position is unchanged. */
    boolean moveTo(int newPosition, Instant now) {
        if (position == newPosition) {
            return false;
        }
        position = newPosition;
        updatedAt = now;
        return true;
    }

    /** True if anything other than the state differs from {@code d}. */
    boolean otherFieldsDiffer(Details d) {
        return !Objects.equals(name, d.name())
                || !Objects.equals(scheduledAt, d.scheduledAt())
                || !Objects.equals(location, d.location())
                || !Objects.equals(note, d.note());
    }

    private void apply(Details d) {
        name = d.name();
        state = d.state();
        scheduledAt = d.scheduledAt();
        location = d.location();
        note = d.note();
    }
}
