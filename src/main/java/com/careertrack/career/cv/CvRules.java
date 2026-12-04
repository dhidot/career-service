package com.careertrack.career.cv;

import com.careertrack.career.common.ApiException;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;

/** Checks of an uploaded file. A PDF signature is not a virus scan. */
final class CvRules {

    static final int MAX_BYTES = 2 * 1024 * 1024;
    static final int MAX_NAME = 120;

    /** The end marker must be near the end; some tools add bytes after it. */
    private static final int TAIL = 2048;

    private CvRules() {
    }

    static void requirePdf(byte[] content) {
        String head = new String(content, 0, Math.min(content.length, 8), StandardCharsets.ISO_8859_1);
        int from = Math.max(0, content.length - TAIL);
        String tail = new String(content, from, content.length - from, StandardCharsets.ISO_8859_1);
        if (!head.matches("%PDF-[12]\\.[0-9]") || !tail.contains("%%EOF")) {
            throw ApiException.badRequest("The file is not a valid PDF");
        }
    }

    /** A harmless display name that always ends in .pdf. */
    static String cleanName(String raw) {
        String name = Normalizer.normalize(raw == null ? "" : raw, Normalizer.Form.NFC)
                // Control and invisible characters (they can disguise an extension), and unpaired surrogates.
                .replaceAll("[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]", "")
                .replaceAll("[\\\\/:*?\"<>|;%]", "_")
                .strip();
        if (name.regionMatches(true, Math.max(0, name.length() - 4), ".pdf", 0, 4)) {
            name = name.substring(0, name.length() - 4);
        }
        name = name.replaceAll("^[.\\s]+|[.\\s]+$", "");
        int max = MAX_NAME - 4;
        if (name.length() > max) {
            int end = Character.isHighSurrogate(name.charAt(max - 1)) ? max - 1 : max;
            name = name.substring(0, end);
        }
        return (name.isBlank() ? "CV" : name) + ".pdf";
    }
}
