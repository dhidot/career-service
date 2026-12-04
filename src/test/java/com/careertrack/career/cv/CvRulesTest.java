package com.careertrack.career.cv;

import com.careertrack.career.common.ApiException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CvRulesTest {

    @Test
    void acceptsOnlyPdfContent() {
        assertThatCode(() -> CvRules.requirePdf(bytes("%PDF-1.7\nx\n%%EOF\n"))).doesNotThrowAnyException();
        for (String bad : new String[]{"", "%PDF", "%PDF-1.7 no end", "<html>%PDF-1.7 %%EOF", "MZ %%EOF"}) {
            assertThatThrownBy(() -> CvRules.requirePdf(bytes(bad))).isInstanceOf(ApiException.class);
        }
    }

    @Test
    void cleansNames() {
        assertThat(CvRules.cleanName("CV Dhito.PDF")).isEqualTo("CV Dhito.pdf");
        assertThat(CvRules.cleanName("../../etc/passwd")).isEqualTo("_.._etc_passwd.pdf");
        assertThat(CvRules.cleanName("a\r\nSet-Cookie: x\".pdf")).isEqualTo("aSet-Cookie_ x_.pdf");
        assertThat(CvRules.cleanName("cv\u202Efdp.exe")).isEqualTo("cvfdp.exe.pdf");
        assertThat(CvRules.cleanName(null)).isEqualTo("CV.pdf");
        assertThat(CvRules.cleanName(".pdf")).isEqualTo("CV.pdf");
        assertThat(CvRules.cleanName("x".repeat(500))).hasSize(CvRules.MAX_NAME);
        assertThat(CvRules.cleanName("x".repeat(115) + "\uD83D\uDE00")).isEqualTo("x".repeat(115) + ".pdf");
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }
}
