package com.careertrack.career.application;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A user's reusable, ordered list of step names. */
@Entity
@Table(name = "step_templates")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StepTemplate {

    @Id
    private UUID id;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private UUID ownerUserId;

    @Column(nullable = false, length = 100)
    private String name;

    /** SUBSELECT: one extra query for the whole list, not one per template. */
    @ElementCollection(fetch = FetchType.EAGER)
    @Fetch(FetchMode.SUBSELECT)
    @CollectionTable(name = "step_template_items", joinColumns = @JoinColumn(name = "template_id"))
    @OrderColumn(name = "position")
    @Column(name = "name", nullable = false, length = 100)
    private List<String> stepNames = new ArrayList<>();

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    static StepTemplate create(UUID owner, String name, List<String> stepNames, Instant now) {
        StepTemplate t = new StepTemplate();
        t.id = UUID.randomUUID();
        t.ownerUserId = owner;
        t.name = name;
        t.stepNames.addAll(stepNames);
        t.createdAt = now;
        t.updatedAt = now;
        return t;
    }

    /** Does nothing when nothing changed. */
    void update(String newName, List<String> newStepNames, Instant now) {
        boolean sameSteps = List.copyOf(stepNames).equals(newStepNames);
        if (name.equals(newName) && sameSteps) {
            return;
        }
        name = newName;
        if (!sameSteps) {
            stepNames.clear();
            stepNames.addAll(newStepNames);
        }
        updatedAt = now;
    }
}
