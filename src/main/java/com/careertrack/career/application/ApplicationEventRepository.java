package com.careertrack.career.application;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ApplicationEventRepository extends JpaRepository<ApplicationEvent, UUID> {

    /** Scoped by owner too, so a timeline can never leak across users. */
    List<ApplicationEvent> findByApplicationIdAndOwnerUserIdOrderByOccurredAtDescIdDesc(
            UUID applicationId, UUID ownerUserId);
}
