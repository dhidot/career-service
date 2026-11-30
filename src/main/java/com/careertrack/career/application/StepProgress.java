package com.careertrack.career.application;

import java.util.List;

/**
 * "Where is this application now", summarised from its ordered steps for
 * list and board cards. Same rules as the web tracker
 * (careertrack-frontend lib/step-progress.ts):
 * <ol>
 *   <li>the first FAILED step stops the process (STOPPED),</li>
 *   <li>else the earliest IN_PROGRESS step is current (ACTIVE),</li>
 *   <li>else the first PENDING step is next (NEXT),</li>
 *   <li>else every step passed or was skipped (COMPLETE).</li>
 * </ol>
 * PASSED and SKIPPED count as done.
 *
 * @param stepName  the current / next / failed step; null when COMPLETE
 * @param stepIndex zero-based index of that step; -1 when COMPLETE
 */
public record StepProgress(Kind kind, String stepName, int stepIndex, int done, int total) {

    public enum Kind {
        ACTIVE,
        NEXT,
        STOPPED,
        COMPLETE
    }

    /** Null when the application has no steps. {@code steps} must be in position order. */
    static StepProgress of(List<ApplicationStep> steps) {
        if (steps.isEmpty()) {
            return null;
        }
        int total = steps.size();
        int done = (int) steps.stream()
                .filter(s -> s.getState() == StepState.PASSED || s.getState() == StepState.SKIPPED)
                .count();

        int failed = indexOf(steps, StepState.FAILED);
        if (failed >= 0) {
            return new StepProgress(Kind.STOPPED, steps.get(failed).getName(), failed, done, total);
        }
        int active = indexOf(steps, StepState.IN_PROGRESS);
        if (active >= 0) {
            return new StepProgress(Kind.ACTIVE, steps.get(active).getName(), active, done, total);
        }
        int next = indexOf(steps, StepState.PENDING);
        if (next >= 0) {
            return new StepProgress(Kind.NEXT, steps.get(next).getName(), next, done, total);
        }
        return new StepProgress(Kind.COMPLETE, null, -1, done, total);
    }

    private static int indexOf(List<ApplicationStep> steps, StepState state) {
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).getState() == state) {
                return i;
            }
        }
        return -1;
    }
}
