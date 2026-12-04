package com.careertrack.career.cv;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
class CvRepository {

    record Cv(UUID owner, UUID id, String objectKey, String fileName, long sizeBytes, String sha256,
              Instant uploadedAt) {
        CvResponse response() {
            return new CvResponse(id, fileName, sizeBytes, uploadedAt);
        }
    }

    private final JdbcClient jdbc;

    /** Held until the transaction ends. */
    void lock(String name) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:name, 0))").param("name", "cv:" + name)
                .query((rs, n) -> 1).single();
    }

    Optional<Cv> find(UUID owner) {
        return jdbc.sql("SELECT * FROM cvs WHERE owner_user_id = :owner").param("owner", owner)
                .query((rs, n) -> new Cv(rs.getObject("owner_user_id", UUID.class), rs.getObject("id", UUID.class),
                        rs.getString("object_key"), rs.getString("file_name"), rs.getLong("size_bytes"),
                        rs.getString("sha256"), rs.getTimestamp("uploaded_at").toInstant()))
                .optional();
    }

    void save(Cv cv) {
        jdbc.sql("""
                        INSERT INTO cvs (owner_user_id, id, object_key, file_name, size_bytes, sha256, uploaded_at)
                        VALUES (:owner, :id, :key, :name, :size, :sha, :at)
                        ON CONFLICT (owner_user_id) DO UPDATE SET id = :id, object_key = :key, file_name = :name,
                            size_bytes = :size, sha256 = :sha, uploaded_at = :at""")
                .param("owner", cv.owner()).param("id", cv.id()).param("key", cv.objectKey())
                .param("name", cv.fileName()).param("size", cv.sizeBytes()).param("sha", cv.sha256())
                .param("at", cv.uploadedAt().atOffset(ZoneOffset.UTC)).update();
    }

    void remove(UUID owner) {
        jdbc.sql("DELETE FROM cvs WHERE owner_user_id = :owner").param("owner", owner).update();
    }

    /** Everything that is, or may still be, in storage. */
    long storedBytes() {
        return jdbc.sql("""
                SELECT (SELECT COALESCE(SUM(size_bytes), 0) FROM cvs)
                     + (SELECT COALESCE(SUM(size_bytes), 0) FROM cv_pending_deletes)""").query(Long.class).single();
    }

    void addPending(String key, long size, Instant due) {
        jdbc.sql("INSERT INTO cv_pending_deletes (object_key, size_bytes, due_at) VALUES (:key, :size, :due)")
                .param("key", key).param("size", size).param("due", due.atOffset(ZoneOffset.UTC)).update();
    }

    boolean removePending(String key) {
        return jdbc.sql("DELETE FROM cv_pending_deletes WHERE object_key = :key").param("key", key).update() == 1;
    }

    List<String> duePending(Instant now, int limit) {
        return jdbc.sql("""
                        SELECT object_key FROM cv_pending_deletes WHERE due_at <= :now
                        ORDER BY due_at LIMIT :limit""")
                .param("now", now.atOffset(ZoneOffset.UTC)).param("limit", limit).query(String.class).list();
    }

    /** Counts one use unless the limit is reached. Safe under parallel requests. */
    boolean use(String scope, String kind, LocalDate day, int max) {
        return jdbc.sql("""
                        INSERT INTO cv_usage (scope, kind, day, used) VALUES (:scope, :kind, :day, 1)
                        ON CONFLICT (scope, kind, day) DO UPDATE SET used = cv_usage.used + 1
                        WHERE cv_usage.used < :max""")
                .param("scope", scope).param("kind", kind).param("day", day).param("max", max).update() == 1;
    }

    void purgeUsageBefore(LocalDate day) {
        jdbc.sql("DELETE FROM cv_usage WHERE day < :day").param("day", day).update();
    }
}
