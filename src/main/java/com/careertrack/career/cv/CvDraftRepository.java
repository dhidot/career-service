package com.careertrack.career.cv;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
class CvDraftRepository {

    record Row(String content, int revision, Instant updatedAt) {
    }

    private final JdbcClient jdbc;

    Optional<Row> find(UUID owner) {
        return jdbc.sql("SELECT content::text AS content, revision, updated_at FROM cv_drafts WHERE owner_user_id = :owner")
                .param("owner", owner)
                .query((rs, n) -> new Row(rs.getString("content"), rs.getInt("revision"),
                        rs.getTimestamp("updated_at").toInstant()))
                .optional();
    }

    /** The first save. Empty if the user already has a draft. */
    Optional<Integer> insert(UUID owner, String content, Instant at) {
        return jdbc.sql("""
                        INSERT INTO cv_drafts (owner_user_id, content, revision, updated_at)
                        VALUES (:owner, CAST(:content AS jsonb), 1, :at)
                        ON CONFLICT (owner_user_id) DO NOTHING
                        RETURNING revision""")
                .param("owner", owner).param("content", content).param("at", at.atOffset(ZoneOffset.UTC))
                .query(Integer.class).optional();
    }

    /** Later saves. Empty if the stored revision is not the one the user last saw. */
    Optional<Integer> update(UUID owner, int expected, String content, Instant at) {
        return jdbc.sql("""
                        UPDATE cv_drafts SET content = CAST(:content AS jsonb), revision = revision + 1, updated_at = :at
                        WHERE owner_user_id = :owner AND revision = :expected
                        RETURNING revision""")
                .param("owner", owner).param("expected", expected).param("content", content)
                .param("at", at.atOffset(ZoneOffset.UTC))
                .query(Integer.class).optional();
    }
}
