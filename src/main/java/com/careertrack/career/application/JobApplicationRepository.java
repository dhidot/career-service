package com.careertrack.career.application;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/**
 * Every query takes the owner explicitly. There is intentionally no
 * "find by id" without an owner: a record of another user must behave
 * exactly like a missing one (404).
 */
public interface JobApplicationRepository extends JpaRepository<JobApplication, UUID> {

    Page<JobApplication> findByOwnerUserIdAndArchivedAtIsNull(UUID ownerUserId, Pageable pageable);

    Page<JobApplication> findByOwnerUserIdAndArchivedAtIsNotNull(UUID ownerUserId, Pageable pageable);
}
