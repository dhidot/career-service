package com.careertrack.career.cv;

import com.careertrack.career.common.ApiException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CvDraftRulesTest {

    private static CvDraft.Item job(String id, String start, String end, boolean current) {
        return new CvDraft.Item(id, "Engineer", "PT Contoh", "", start, end, current, List.of("Did things"), null, null);
    }

    private static CvDraft draft(CvDraft.Section... sections) {
        return new CvDraft(1, "classic", null, List.of(sections));
    }

    private static CvDraft.Section experience(CvDraft.Item... items) {
        return new CvDraft.Section("s1", "experience", "Experience", false, null, List.of(items));
    }

    @Test
    void fillsInMissingParts() {
        CvDraft clean = CvDraftRules.clean(new CvDraft(1, "classic", null, null));

        assertThat(clean.profile().fullName()).isEmpty();
        assertThat(clean.profile().links()).isEmpty();
        assertThat(clean.sections()).isEmpty();
    }

    @Test
    void skillsKeepOnlyLabelAndValue() {
        CvDraft.Item mixed = new CvDraft.Item("i1", "dropped", "dropped", "", "2020", "", false, List.of("dropped"),
                "Languages", "Java");
        CvDraft clean = CvDraftRules.clean(draft(new CvDraft.Section("s1", "skills", "Skills", false, "", List.of(mixed))));

        CvDraft.Item item = clean.sections().getFirst().items().getFirst();
        assertThat(item.label()).isEqualTo("Languages");
        assertThat(item.title()).isEmpty();
        assertThat(item.bullets()).isEmpty();
        assertThat(item.start()).isEmpty();
    }

    @Test
    void checksDates() {
        CvDraftRules.clean(draft(experience(job("i1", "2024", "2024-03", false))));
        CvDraftRules.clean(draft(experience(job("i1", "2024-03", "", true))));

        assertThatThrownBy(() -> CvDraftRules.clean(draft(experience(job("i1", "2024-13", "", false)))))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> CvDraftRules.clean(draft(experience(job("i1", "03/2024", "", false)))))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> CvDraftRules.clean(draft(experience(job("i1", "2024", "2023-12", false)))))
                .hasMessageContaining("before the start");
        assertThatThrownBy(() -> CvDraftRules.clean(draft(experience(job("i1", "2024", "2025", true)))))
                .hasMessageContaining("ongoing");
    }

    @Test
    void onlyTheSummaryMayHaveLineBreaks() {
        CvDraft.Section summary = new CvDraft.Section("s1", "summary", "Summary", false, "One\nTwo", null);
        assertThat(CvDraftRules.clean(draft(summary)).sections().getFirst().text()).isEqualTo("One\nTwo");

        CvDraft.Item broken = new CvDraft.Item("i1", "Line\nbreak", "", "", "", "", false, null, null, null);
        assertThatThrownBy(() -> CvDraftRules.clean(draft(experience(broken))))
                .hasMessageContaining("invalid character");
        assertThatThrownBy(() -> CvDraftRules.line("a\u0000b", 10, "x")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> CvDraftRules.text("a b", 10, "x")).isInstanceOf(ApiException.class);
    }

    @Test
    void summaryHasNoItemsAndOthersHaveNoText() {
        CvDraft.Section summaryWithItems =
                new CvDraft.Section("s1", "summary", "Summary", false, "", List.of(job("i1", "", "", false)));
        CvDraft.Section experienceWithText =
                new CvDraft.Section("s1", "experience", "Experience", false, "text", List.of());

        assertThatThrownBy(() -> CvDraftRules.clean(draft(summaryWithItems))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> CvDraftRules.clean(draft(experienceWithText))).isInstanceOf(ApiException.class);
    }

    @Test
    void enforcesCounts() {
        List<String> nine = List.of("1", "2", "3", "4", "5", "6", "7", "8", "9");
        CvDraft.Item tooManyPoints = new CvDraft.Item("i1", "", "", "", "", "", false, nine, null, null);
        assertThatThrownBy(() -> CvDraftRules.clean(draft(experience(tooManyPoints))))
                .hasMessageContaining("at most 8");

        CvDraft.Profile links = new CvDraft.Profile("", "", "", "", "", List.of("a", "b", "c", "d", "e"));
        assertThatThrownBy(() -> CvDraftRules.clean(new CvDraft(1, "classic", links, null)))
                .hasMessageContaining("at most 4");

        assertThatThrownBy(() -> CvDraftRules.line("x".repeat(301), CvDraftRules.MAX_LINE, "point"))
                .hasMessageContaining("at most 300");
    }

    @Test
    void idsAreSafeAndUnique() {
        assertThatThrownBy(() -> CvDraftRules.clean(draft(experience(job("bad id", "", "", false)))))
                .hasMessageContaining("Invalid id");
        assertThatThrownBy(() -> CvDraftRules.clean(draft(experience(job("s1", "", "", false)))))
                .hasMessageContaining("Duplicate id");
    }

    @Test
    void refusesUnknownTemplateOrVersion() {
        assertThatThrownBy(() -> CvDraftRules.clean(new CvDraft(1, "fancy", null, null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> CvDraftRules.clean(new CvDraft(0, "classic", null, null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> CvDraftRules.clean(null)).isInstanceOf(ApiException.class);
    }
}
