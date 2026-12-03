package com.careertrack.career.application;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** One private free-text note on an application. Plain text, never HTML. */
@Entity
@Table(name = "application_notes")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApplicationNote {

    static final int MAX_LENGTH = 5000;

    @Id
    private UUID id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private UUID applicationId;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private UUID ownerUserId;

    @Column(nullable = false, length = MAX_LENGTH)
    private String body;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    static ApplicationNote create(JobApplication application, String body, Instant now) {
        ApplicationNote n = new ApplicationNote();
        n.id = UUID.randomUUID();
        n.applicationId = application.getId();
        n.ownerUserId = application.getOwnerUserId();
        n.body = body;
        n.createdAt = now;
        n.updatedAt = now;
        return n;
    }

    /** Returns false when nothing changed. */
    boolean update(String newBody, Instant now) {
        if (body.equals(newBody)) {
            return false;
        }
        body = newBody;
        updatedAt = now;
        return true;
    }
}
