package com.careertrack.career.application;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Every query is scoped by owner as well as application. */
public interface ApplicationStepRepository extends JpaRepository<ApplicationStep, UUID> {

    List<ApplicationStep> findByApplicationIdAndOwnerUserIdOrderByPositionAsc(UUID applicationId, UUID ownerUserId);

    /** Steps of several applications at once (for list/board summaries): one query per page. */
    List<ApplicationStep> findByApplicationIdInAndOwnerUserIdOrderByApplicationIdAscPositionAsc(
            Collection<UUID> applicationIds, UUID ownerUserId);

    Optional<ApplicationStep> findByIdAndApplicationIdAndOwnerUserId(UUID id, UUID applicationId, UUID ownerUserId);
}
