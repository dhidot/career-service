package com.careertrack.career.application;

import java.util.List;

/**
 * Scheduled steps of active applications, earliest first.
 *
 * @param truncated true when the range holds more items than are returned
 */
public record CalendarResponse(List<DashboardResponse.UpcomingStep> items, boolean truncated) {
}
