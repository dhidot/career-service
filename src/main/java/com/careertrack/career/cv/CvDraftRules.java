package com.careertrack.career.cv;

import com.careertrack.career.common.ApiException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Checks a draft and fills in missing parts. Empty text is allowed everywhere,
 * because a draft is saved while the user is still typing. The browser checks
 * the same limits first; these exist so a direct API call cannot get around them.
 */
final class CvDraftRules {

    static final int VERSION = 1;
    static final Set<String> TEMPLATES = Set.of("classic");
    static final Set<String> KINDS =
            Set.of("summary", "experience", "education", "skills", "projects", "certifications", "custom");

    /** The stored JSON, in UTF-8 bytes. */
    static final int MAX_BYTES = 64 * 1024;
    static final int MAX_SECTIONS = 12;
    static final int MAX_ITEMS = 15;
    static final int MAX_BULLETS = 8;
    static final int MAX_LINKS = 4;
    static final int MAX_LINE = 300;
    static final int MAX_SUMMARY = 1_000;

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,24}");
    /** "2024" or "2024-03". */
    private static final Pattern DATE = Pattern.compile("\\d{4}(-(0[1-9]|1[0-2]))?");

    private CvDraftRules() {
    }

    static CvDraft clean(CvDraft draft) {
        if (draft == null) {
            throw ApiException.badRequest("The CV is missing");
        }
        if (draft.version() != VERSION) {
            throw ApiException.badRequest("Unsupported CV version");
        }
        if (!TEMPLATES.contains(draft.template())) {
            throw ApiException.badRequest("Unknown CV template");
        }

        List<CvDraft.Section> sections = list(draft.sections());
        if (sections.size() > MAX_SECTIONS) {
            throw ApiException.badRequest("A CV can have at most " + MAX_SECTIONS + " sections");
        }
        Set<String> ids = new HashSet<>();
        List<CvDraft.Section> cleanSections = new ArrayList<>();
        for (CvDraft.Section section : sections) {
            cleanSections.add(section(section, ids));
        }
        return new CvDraft(VERSION, draft.template(), profile(draft.profile()), cleanSections);
    }

    private static CvDraft.Profile profile(CvDraft.Profile p) {
        if (p == null) {
            return new CvDraft.Profile("", "", "", "", "", List.of());
        }
        List<String> links = list(p.links());
        if (links.size() > MAX_LINKS) {
            throw ApiException.badRequest("A CV can have at most " + MAX_LINKS + " links");
        }
        List<String> cleanLinks = new ArrayList<>();
        for (String link : links) {
            cleanLinks.add(line(link, 200, "link"));
        }
        return new CvDraft.Profile(
                line(p.fullName(), 80, "full name"),
                line(p.headline(), 100, "headline"),
                line(p.email(), 254, "email"),
                line(p.phone(), 40, "phone"),
                line(p.location(), 100, "location"),
                cleanLinks);
    }

    private static CvDraft.Section section(CvDraft.Section s, Set<String> ids) {
        if (s == null) {
            throw ApiException.badRequest("A section is empty");
        }
        id(s.id(), ids);
        if (!KINDS.contains(s.kind())) {
            throw ApiException.badRequest("Unknown section type");
        }
        String title = line(s.title(), 60, "section title");

        if (s.kind().equals("summary")) {
            if (!list(s.items()).isEmpty()) {
                throw ApiException.badRequest("A summary has text, not items");
            }
            return new CvDraft.Section(s.id(), s.kind(), title, yes(s.hidden()),
                    text(s.text(), MAX_SUMMARY, "summary"), List.of());
        }

        if (s.text() != null && !s.text().isEmpty()) {
            throw ApiException.badRequest("Only a summary has free text");
        }
        List<CvDraft.Item> items = list(s.items());
        if (items.size() > MAX_ITEMS) {
            throw ApiException.badRequest("A section can have at most " + MAX_ITEMS + " items");
        }
        boolean skills = s.kind().equals("skills");
        List<CvDraft.Item> cleanItems = new ArrayList<>();
        for (CvDraft.Item item : items) {
            cleanItems.add(skills ? skill(item, ids) : entry(item, ids));
        }
        return new CvDraft.Section(s.id(), s.kind(), title, yes(s.hidden()), "", cleanItems);
    }

    /** A row like "Languages: Java, SQL". */
    private static CvDraft.Item skill(CvDraft.Item i, Set<String> ids) {
        if (i == null) {
            throw ApiException.badRequest("An item is empty");
        }
        id(i.id(), ids);
        return new CvDraft.Item(i.id(), "", "", "", "", "", false, List.of(),
                line(i.label(), 60, "skill group"), line(i.value(), MAX_LINE, "skills"));
    }

    /** A job, a school, a project, a certificate, or a custom entry. */
    private static CvDraft.Item entry(CvDraft.Item i, Set<String> ids) {
        if (i == null) {
            throw ApiException.badRequest("An item is empty");
        }
        id(i.id(), ids);
        String start = date(i.start());
        String end = date(i.end());
        if (yes(i.current()) && !end.isEmpty()) {
            throw ApiException.badRequest("An ongoing item has no end date");
        }
        if (!start.isEmpty() && !end.isEmpty() && end.compareTo(start) < 0) {
            throw ApiException.badRequest("The end date is before the start date");
        }
        List<String> bullets = list(i.bullets());
        if (bullets.size() > MAX_BULLETS) {
            throw ApiException.badRequest("An item can have at most " + MAX_BULLETS + " points");
        }
        List<String> cleanBullets = new ArrayList<>();
        for (String bullet : bullets) {
            cleanBullets.add(line(bullet, MAX_LINE, "point"));
        }
        return new CvDraft.Item(i.id(), line(i.title(), 120, "title"), line(i.org(), 120, "organization"),
                line(i.location(), 80, "location"), start, end, yes(i.current()), cleanBullets, "", "");
    }

    /** Ids are chosen by the browser and must be unique in the whole CV. */
    private static void id(String id, Set<String> ids) {
        if (id == null || !ID.matcher(id).matches()) {
            throw ApiException.badRequest("Invalid id in the CV");
        }
        if (!ids.add(id)) {
            throw ApiException.badRequest("Duplicate id in the CV");
        }
    }

    /** Compared as text: "2024" sorts before "2024-03", which is what we want. */
    private static String date(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (!DATE.matcher(value).matches()) {
            throw ApiException.badRequest("Dates look like 2024 or 2024-03");
        }
        return value;
    }

    /** One line: no line breaks or other control characters. */
    static String line(String value, int max, String field) {
        return check(value, max, field, false);
    }

    /** Several lines are fine. */
    static String text(String value, int max, String field) {
        return check(value, max, field, true);
    }

    private static String check(String value, int max, String field, boolean lines) {
        if (value == null) {
            return "";
        }
        if (value.length() > max) {
            throw ApiException.badRequest("The " + field + " can be at most " + max + " characters");
        }
        for (int k = 0; k < value.length(); k++) {
            char c = value.charAt(k);
            boolean allowed = lines && c == '\n';
            if ((Character.isISOControl(c) && !allowed) || c == ' ' || c == ' ') {
                throw ApiException.badRequest("The " + field + " contains an invalid character");
            }
        }
        return value;
    }

    /** A missing yes/no means no. */
    private static boolean yes(Boolean value) {
        return Boolean.TRUE.equals(value);
    }

    private static <T> List<T> list(List<T> value) {
        return value == null ? List.of() : value;
    }
}
