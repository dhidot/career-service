package com.careertrack.career.application;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Every query takes the owner explicitly. There is intentionally no
 * owner-less lookup: a record of another user must behave exactly like a
 * missing one (404).
 */
public interface JobApplicationRepository
        extends JpaRepository<JobApplication, UUID>, JpaSpecificationExecutor<JobApplication> {

    Optional<JobApplication> findByIdAndOwnerUserId(UUID id, UUID ownerUserId);

    /** Active applications per status, for the board column totals. */
    @Query("""
            select a.status as status, count(a) as total from JobApplication a
            where a.ownerUserId = :owner and a.archivedAt is null
            group by a.status""")
    List<StatusCount> countActiveByStatus(@Param("owner") UUID owner);

    /** Every application per status, archived included (for the response rate). */
    @Query("""
            select a.status as status, count(a) as total from JobApplication a
            where a.ownerUserId = :owner
            group by a.status""")
    List<StatusCount> countAllByStatus(@Param("owner") UUID owner);

    /**
     * Sent applications whose applied day (applied_at, else the creation day in
     * UTC) is on or after {@code since}.
     */
    @Query(value = """
            select count(*) from applications
            where owner_user_id = :owner
              and status <> 'WISHLIST'
              and coalesce(applied_at, cast(created_at at time zone 'UTC' as date)) >= :since""",
            nativeQuery = true)
    long countAppliedSince(@Param("owner") UUID owner, @Param("since") java.time.LocalDate since);

    interface StatusCount {
        ApplicationStatus getStatus();

        long getTotal();
    }

    /**
     * Same lookup with SELECT ... FOR UPDATE. Step changes lock the parent
     * row, so concurrent step requests on one application run one after
     * another (step limit and positions stay consistent).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from JobApplication a where a.id = :id and a.ownerUserId = :owner")
    Optional<JobApplication> findForUpdate(@Param("id") UUID id, @Param("owner") UUID owner);

    /**
     * Marks activity without bumping the optimistic-lock version: a step
     * change must not make the detail page's next status change a 409.
     */
    @Modifying(flushAutomatically = true)
    @Query("update JobApplication a set a.updatedAt = :now where a.id = :id")
    void touch(@Param("id") UUID id, @Param("now") Instant now);

    // ------------------------------------------------------------------
    // Filters for the list endpoint. Predicates are only added when a
    // filter is present, so no null parameters reach Postgres.
    // ------------------------------------------------------------------

    static Specification<JobApplication> ownedBy(UUID owner) {
        return (root, query, cb) -> cb.equal(root.get("ownerUserId"), owner);
    }

    static Specification<JobApplication> archived(boolean archived) {
        return (root, query, cb) -> archived
                ? cb.isNotNull(root.get("archivedAt"))
                : cb.isNull(root.get("archivedAt"));
    }

    static Specification<JobApplication> withStatus(ApplicationStatus status) {
        return (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    /** Case-insensitive "contains" on company or position; % and _ are literal. */
    static Specification<JobApplication> matching(String text) {
        String pattern = "%" + text.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_") + "%";
        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("companyName")), pattern, '\\'),
                cb.like(cb.lower(root.get("positionTitle")), pattern, '\\')
        );
    }
}
