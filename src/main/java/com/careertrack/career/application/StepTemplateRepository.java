package com.careertrack.career.application;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Every query is scoped by owner. */
public interface StepTemplateRepository extends JpaRepository<StepTemplate, UUID> {

    @Query("select t from StepTemplate t where t.ownerUserId = :owner order by lower(t.name), t.id")
    List<StepTemplate> findAllOf(@Param("owner") UUID owner);

    Optional<StepTemplate> findByIdAndOwnerUserId(UUID id, UUID ownerUserId);

    long countByOwnerUserId(UUID ownerUserId);

    @Query("""
            select count(t) > 0 from StepTemplate t
            where t.ownerUserId = :owner and lower(t.name) = lower(:name) and t.id <> :except""")
    boolean nameTaken(@Param("owner") UUID owner, @Param("name") String name, @Param("except") UUID except);

    /** One template change per owner at a time, until the transaction ends. */
    @Query(value = "select 1 from (select pg_advisory_xact_lock(hashtextextended('step-templates:' || :owner, 0))) l",
            nativeQuery = true)
    Integer lockOwner(@Param("owner") String owner);
}
