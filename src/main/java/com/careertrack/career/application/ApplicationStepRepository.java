package com.careertrack.career.application;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Every query is scoped by owner as well as application. */
public interface ApplicationStepRepository extends JpaRepository<ApplicationStep, UUID> {

    List<ApplicationStep> findByApplicationIdAndOwnerUserIdOrderByPositionAsc(UUID applicationId, UUID ownerUserId);

    Optional<ApplicationStep> findByIdAndApplicationIdAndOwnerUserId(UUID id, UUID applicationId, UUID ownerUserId);
}
