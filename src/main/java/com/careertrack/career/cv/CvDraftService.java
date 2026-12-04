package com.careertrack.career.cv;

import com.careertrack.career.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

/**
 * The CV builder's draft: one per user. Saved often (the editor saves by
 * itself while the user types), so each save is small and limited per day.
 */
@Service
public class CvDraftService {

    /** About one save every 15 seconds for 8 hours: far above real editing. */
    static final int SAVES_PER_DAY = 2_000;
    private static final String SAVE = "DRAFT";

    /** A save request: the content plus the revision the user last saw (0 = none yet). */
    record SaveRequest(int revision, CvDraft content) {
    }

    private final CvDraftRepository drafts;
    private final CvRepository usage;
    private final JsonMapper json;
    private final Clock clock;

    CvDraftService(CvDraftRepository drafts, CvRepository usage, JsonMapper json, Clock clock) {
        this.drafts = drafts;
        this.usage = usage;
        this.json = json;
        this.clock = clock;
    }

    Optional<CvDraftResponse> find(UUID owner) {
        return drafts.find(owner).map(row ->
                new CvDraftResponse(json.readValue(row.content(), CvDraft.class), row.revision(), row.updatedAt()));
    }

    /** Counted before the body is read, so failed attempts count too. */
    void startSave(UUID owner) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        if (!usage.use(owner.toString(), SAVE, today, SAVES_PER_DAY)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "You saved your CV too many times today. Please try again tomorrow.");
        }
    }

    CvDraftResponse.Saved save(UUID owner, byte[] body) {
        SaveRequest request;
        try {
            request = json.readValue(body, SaveRequest.class);
        } catch (JacksonException e) {
            throw ApiException.badRequest("Malformed request body");
        }
        if (request == null || request.revision() < 0) {
            throw ApiException.badRequest("Invalid revision");
        }

        String content = json.writeValueAsString(CvDraftRules.clean(request.content()));
        if (content.getBytes(StandardCharsets.UTF_8).length > CvDraftRules.MAX_BYTES) {
            throw tooLarge();
        }

        Instant now = clock.instant();
        Optional<Integer> revision = request.revision() == 0
                ? drafts.insert(owner, content, now)
                : drafts.update(owner, request.revision(), content, now);
        return revision.map(r -> new CvDraftResponse.Saved(r, now)).orElseThrow(CvDraftService::stale);
    }

    static ApiException tooLarge() {
        return new ApiException(HttpStatus.valueOf(413), "The CV is too large. Please shorten it.");
    }

    static ApiException stale() {
        return new ApiException(HttpStatus.CONFLICT,
                "Your CV was changed in another tab or device. Reload to see the latest version.");
    }
}
