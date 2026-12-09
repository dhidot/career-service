package com.careertrack.career.account;

import com.careertrack.career.cv.CvService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * Everything this service keeps about one user: a copy for the user
 * (export), and removal when the account is deleted.
 */
@Service
public class AccountDataService {

    // Postgres builds the JSON, so every column is included without a
    // matching Java class. The owner id is left out: it is the same everywhere.
    private static final String EXPORT = """
            SELECT json_build_object(
              'applications', COALESCE((SELECT jsonb_agg(to_jsonb(a) - 'owner_user_id' ORDER BY a.created_at)
                  FROM applications a WHERE a.owner_user_id = :owner), '[]'::jsonb),
              'steps', COALESCE((SELECT jsonb_agg(to_jsonb(s) - 'owner_user_id' ORDER BY s.application_id, s.position)
                  FROM application_steps s WHERE s.owner_user_id = :owner), '[]'::jsonb),
              'notes', COALESCE((SELECT jsonb_agg(to_jsonb(n) - 'owner_user_id' ORDER BY n.created_at)
                  FROM application_notes n WHERE n.owner_user_id = :owner), '[]'::jsonb),
              'history', COALESCE((SELECT jsonb_agg(to_jsonb(e) - 'owner_user_id' ORDER BY e.occurred_at)
                  FROM application_events e WHERE e.owner_user_id = :owner), '[]'::jsonb),
              'stepTemplates', COALESCE((SELECT jsonb_agg(jsonb_build_object(
                      'name', t.name,
                      'createdAt', t.created_at,
                      'steps', COALESCE((SELECT jsonb_agg(i.name ORDER BY i.position)
                          FROM step_template_items i WHERE i.template_id = t.id), '[]'::jsonb))
                  ORDER BY lower(t.name))
                  FROM step_templates t WHERE t.owner_user_id = :owner), '[]'::jsonb),
              'cv', (SELECT jsonb_build_object('fileName', c.file_name, 'sizeBytes', c.size_bytes,
                      'uploadedAt', c.uploaded_at)
                  FROM cvs c WHERE c.owner_user_id = :owner),
              'cvBuilder', (SELECT jsonb_build_object('content', d.content, 'updatedAt', d.updated_at)
                  FROM cv_drafts d WHERE d.owner_user_id = :owner)
            )::text""";

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final CvService cvService;

    AccountDataService(JdbcClient jdbc, TransactionTemplate transactions, CvService cvService) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.cvService = cvService;
    }

    /** All of the user's data as one JSON document. The CV file itself is downloaded separately. */
    String export(UUID owner) {
        return jdbc.sql(EXPORT).param("owner", owner).query(String.class).single();
    }

    /** Deletes all of the user's data. Safe to call twice. */
    void deleteAll(UUID owner) {
        transactions.executeWithoutResult(tx -> {
            // Steps, notes, and history go with their application (ON DELETE CASCADE),
            // template steps with their template.
            jdbc.sql("DELETE FROM applications WHERE owner_user_id = :owner").param("owner", owner).update();
            jdbc.sql("DELETE FROM step_templates WHERE owner_user_id = :owner").param("owner", owner).update();
            jdbc.sql("DELETE FROM cv_drafts WHERE owner_user_id = :owner").param("owner", owner).update();
            jdbc.sql("DELETE FROM cv_usage WHERE scope = :scope").param("scope", owner.toString()).update();
        });
        // Last, in its own step: the file in storage.
        cvService.forget(owner);
    }
}
