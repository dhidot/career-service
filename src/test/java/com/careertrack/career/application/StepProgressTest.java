package com.careertrack.career.application;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Same cases as the web tracker's step-progress.test.ts, so both sides agree. */
class StepProgressTest {

    private static List<ApplicationStep> of(StepState... states) {
        List<ApplicationStep> list = new ArrayList<>();
        for (int i = 0; i < states.length; i++) {
            ApplicationStep s = org.springframework.beans.BeanUtils.instantiateClass(ApplicationStep.class);
            ReflectionTestUtils.setField(s, "name", "Step " + (i + 1));
            ReflectionTestUtils.setField(s, "position", i);
            ReflectionTestUtils.setField(s, "state", states[i]);
            list.add(s);
        }
        return list;
    }

    @Test
    void noStepsMeansNoProgress() {
        assertThat(StepProgress.of(List.of())).isNull();
    }

    @Test
    void inProgressStepIsCurrent() {
        assertThat(StepProgress.of(of(StepState.PASSED, StepState.PASSED, StepState.IN_PROGRESS, StepState.PENDING)))
                .isEqualTo(new StepProgress(StepProgress.Kind.ACTIVE, "Step 3", 2, 2, 4));
    }

    @Test
    void earliestInProgressWins() {
        assertThat(StepProgress.of(of(StepState.IN_PROGRESS, StepState.IN_PROGRESS)).stepIndex()).isZero();
    }

    @Test
    void firstPendingIsNextWhenNothingRuns() {
        assertThat(StepProgress.of(of(StepState.PASSED, StepState.SKIPPED, StepState.PENDING)))
                .isEqualTo(new StepProgress(StepProgress.Kind.NEXT, "Step 3", 2, 2, 3));
    }

    @Test
    void firstFailedStopsEvenWithLaterProgress() {
        assertThat(StepProgress.of(of(StepState.PASSED, StepState.FAILED, StepState.IN_PROGRESS, StepState.FAILED)))
                .isEqualTo(new StepProgress(StepProgress.Kind.STOPPED, "Step 2", 1, 1, 4));
    }

    @Test
    void allPassedOrSkippedIsComplete() {
        assertThat(StepProgress.of(of(StepState.PASSED, StepState.SKIPPED)))
                .isEqualTo(new StepProgress(StepProgress.Kind.COMPLETE, null, -1, 2, 2));
    }
}
