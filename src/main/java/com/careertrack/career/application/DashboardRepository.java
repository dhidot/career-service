package com.careertrack.career.application;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Owner-wide read queries for the dashboard. Each returns exactly what the
 * page shows (a join, already limited), so the page costs a fixed number of
 * queries however many applications the user has.
 */
public interface DashboardRepository extends Repository<JobApplication, UUID> {

    @Query("""
            select new com.careertrack.career.application.DashboardResponse$UpcomingStep(
                a.id, a.companyName, a.positionTitle, s.id, s.name, s.state, s.scheduledAt, s.location)
            from ApplicationStep s, JobApplication a
            where s.applicationId = a.id
              and s.ownerUserId = :owner and a.ownerUserId = :owner
              and a.archivedAt is null
              and s.state in (com.careertrack.career.application.StepState.PENDING,
                              com.careertrack.career.application.StepState.IN_PROGRESS)
              and s.scheduledAt >= :from and s.scheduledAt < :until
            order by s.scheduledAt asc, s.id asc""")
    List<DashboardResponse.UpcomingStep> upcoming(@Param("owner") UUID owner, @Param("from") Instant from,
                                                  @Param("until") Instant until, Pageable limit);

    /** Every scheduled step in the range, whatever its state (calendar). */
    @Query("""
            select new com.careertrack.career.application.DashboardResponse$UpcomingStep(
                a.id, a.companyName, a.positionTitle, s.id, s.name, s.state, s.scheduledAt, s.location)
            from ApplicationStep s, JobApplication a
            where s.applicationId = a.id
              and s.ownerUserId = :owner and a.ownerUserId = :owner
              and a.archivedAt is null
              and s.scheduledAt >= :from and s.scheduledAt < :until
            order by s.scheduledAt asc, s.id asc""")
    List<DashboardResponse.UpcomingStep> scheduled(@Param("owner") UUID owner, @Param("from") Instant from,
                                                   @Param("until") Instant until, Pageable limit);

    @Query("""
            select count(s) from ApplicationStep s, JobApplication a
            where s.applicationId = a.id
              and s.ownerUserId = :owner and a.ownerUserId = :owner
              and a.archivedAt is null
              and s.state in (com.careertrack.career.application.StepState.PENDING,
                              com.careertrack.career.application.StepState.IN_PROGRESS)
              and s.scheduledAt >= :from and s.scheduledAt < :until""")
    long countUpcoming(@Param("owner") UUID owner, @Param("from") Instant from, @Param("until") Instant until);

    @Query("""
            select new com.careertrack.career.application.DashboardResponse$Activity(
                a.id, a.companyName, a.positionTitle, e.type, e.fromStatus, e.toStatus,
                e.stepName, e.fromStepState, e.toStepState, e.occurredAt)
            from ApplicationEvent e, JobApplication a
            where e.applicationId = a.id
              and e.ownerUserId = :owner and a.ownerUserId = :owner
            order by e.occurredAt desc, e.id desc""")
    List<DashboardResponse.Activity> recentActivity(@Param("owner") UUID owner, Pageable limit);
}
