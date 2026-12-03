package com.careertrack.career.application;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Every query is scoped by owner as well as application. */
public interface ApplicationNoteRepository extends JpaRepository<ApplicationNote, UUID> {

    List<ApplicationNote> findByApplicationIdAndOwnerUserIdOrderByCreatedAtDescIdDesc(
            UUID applicationId, UUID ownerUserId);

    long countByApplicationIdAndOwnerUserId(UUID applicationId, UUID ownerUserId);

    Optional<ApplicationNote> findByIdAndApplicationIdAndOwnerUserId(UUID id, UUID applicationId, UUID ownerUserId);
}
