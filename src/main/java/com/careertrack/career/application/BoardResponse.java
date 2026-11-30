package com.careertrack.career.application;

import java.util.List;

/**
 * Kanban board of active (non-archived) applications: one column per status,
 * in status order, each with its total and the most recently updated cards.
 */
public record BoardResponse(int perColumn, List<Column> columns) {

    public record Column(ApplicationStatus status, long total, List<ApplicationSummary> items) {
    }
}
