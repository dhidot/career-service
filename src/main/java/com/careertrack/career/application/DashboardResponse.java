package com.careertrack.career.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Overview page data, computed from the caller's applications.
 *
 * @param pipeline       active (non-archived) applications per status, all seven in order
 * @param active         active applications in total
 * @param inProgress     active APPLIED + IN_PROCESS
 * @param offers         active OFFER
 * @param appliedLast7Days  applications (not WISHLIST) applied in the last 7 days; the
 *                          applied date is appliedAt when set, else the creation day (UTC)
 * @param response       response rate over every application that was sent, archived included
 * @param upcoming       next scheduled steps (pending or in progress) of active applications
 * @param upcomingTotal  how many such steps exist in the window, beyond the ones listed
 * @param recentActivity latest timeline events across all applications
 */
public record DashboardResponse(
        List<StatusCount> pipeline,
        long active,
        long inProgress,
        long offers,
        long appliedLast7Days,
        ResponseRate response,
        List<UpcomingStep> upcoming,
        long upcomingTotal,
        int upcomingDays,
        List<Activity> recentActivity
) {

    public record StatusCount(ApplicationStatus status, long count) {
    }

    /**
     * Sent = APPLIED, IN_PROCESS, OFFER, ACCEPTED or REJECTED (WISHLIST was never
     * sent; WITHDRAWN is left out because the user ended it). Responded = sent
     * minus still APPLIED. {@code rate} is null when nothing was sent yet.
     */
    public record ResponseRate(long sent, long responded, Double rate) {
    }

    public record UpcomingStep(
            UUID applicationId,
            String companyName,
            String positionTitle,
            UUID stepId,
            String stepName,
            StepState state,
            Instant scheduledAt,
            String location
    ) {
    }

    public record Activity(
            UUID applicationId,
            String companyName,
            String positionTitle,
            ApplicationEvent.Type type,
            ApplicationStatus fromStatus,
            ApplicationStatus toStatus,
            String stepName,
            StepState fromStepState,
            StepState toStepState,
            Instant occurredAt
    ) {
    }
}
