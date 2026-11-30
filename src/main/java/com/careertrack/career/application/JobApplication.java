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
import java.time.LocalDate;
import java.util.UUID;

/**
 * A job application owned by one user. Named JobApplication (not
 * Application) to avoid clashing with "the application" in Spring terms.
 */
@Entity
@Table(name = "applications")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class JobApplication {

    @Id
    private UUID id;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private UUID ownerUserId;

    @Column(name = "company_name", nullable = false, length = 150)
    private String companyName;

    @Column(name = "position_title", nullable = false, length = 150)
    private String positionTitle;

    @Column(name = "job_url", length = 2048)
    private String jobUrl;

    @Column(length = 150)
    private String location;

    @Enumerated(EnumType.STRING)
    @Column(name = "work_mode", length = 16)
    private WorkMode workMode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ApplicationStatus status;

    /** The date the user actually applied, not when the record was created. */
    @Column(name = "applied_at")
    private LocalDate appliedAt;

    @Column(name = "archived_at")
    private Instant archivedAt;

    /** Optimistic lock: a stale update is answered with 409. */
    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // ------------------------------------------------------------------
    // Behaviour. All changes go through these methods so updatedAt and
    // invariants stay consistent; the service records the matching event.
    // ------------------------------------------------------------------

    static JobApplication create(UUID ownerUserId, ApplicationDetails details,
                                 ApplicationStatus status, Instant now) {
        JobApplication a = new JobApplication();
        a.id = UUID.randomUUID();
        a.ownerUserId = ownerUserId;
        a.apply(details);
        a.status = status;
        a.createdAt = now;
        a.updatedAt = now;
        return a;
    }

    /** Replaces the editable fields. Returns false if nothing changed. */
    boolean updateDetails(ApplicationDetails details, Instant now) {
        ApplicationDetails current = new ApplicationDetails(
                companyName, positionTitle, jobUrl, location, workMode, appliedAt);
        if (current.equals(details)) {
            return false;
        }
        apply(details);
        updatedAt = now;
        return true;
    }

    /** Returns false if the status is already the requested one. */
    boolean changeStatus(ApplicationStatus newStatus, Instant now) {
        if (status == newStatus) {
            return false;
        }
        status = newStatus;
        updatedAt = now;
        return true;
    }

    /** Returns false if the archive state is unchanged. */
    boolean setArchived(boolean archived, Instant now) {
        if (archived == isArchived()) {
            return false;
        }
        archivedAt = archived ? now : null;
        updatedAt = now;
        return true;
    }

    public boolean isArchived() {
        return archivedAt != null;
    }

    private void apply(ApplicationDetails d) {
        companyName = d.companyName();
        positionTitle = d.positionTitle();
        jobUrl = d.jobUrl();
        location = d.location();
        workMode = d.workMode();
        appliedAt = d.appliedAt();
    }
}
