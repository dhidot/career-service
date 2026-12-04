package com.careertrack.career.cv;

import java.util.List;

/**
 * The CV builder's data. Unknown fields are dropped when it is read, and it is
 * stored exactly as {@link CvDraftRules#clean} returns it.
 *
 * <p>A missing yes/no field is read as null and stored as false.
 *
 * <p>One {@link Item} shape serves every section: skills use {@code label} and
 * {@code value}; the other kinds use the rest. Text may hold {@code **bold**}
 * and {@code _italic_} marks; it is never HTML.
 */
public record CvDraft(int version, String template, Profile profile, List<Section> sections) {

    public record Profile(String fullName, String headline, String email, String phone, String location,
                          List<String> links) {
    }

    public record Section(String id, String kind, String title, Boolean hidden, String text, List<Item> items) {
    }

    public record Item(String id, String title, String org, String location, String start, String end,
                       Boolean current, List<String> bullets, String label, String value) {
    }
}
