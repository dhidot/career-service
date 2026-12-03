package com.careertrack.career.application;

import com.careertrack.career.common.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Notes of an application. Changes lock the parent application row
 * (owner-scoped; others get 404) so the note limit holds under concurrent
 * requests, and mark the application as recently active without bumping
 * its version.
 */
@Service
@RequiredArgsConstructor
public class ApplicationNoteService {

    public static final int MAX_NOTES = 100;

    private final JobApplicationRepository applications;
    private final ApplicationNoteRepository notes;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<ApplicationNote> list(UUID owner, UUID applicationId) {
        applications.findByIdAndOwnerUserId(applicationId, owner).orElseThrow(ApiException::notFound);
        return notes.findByApplicationIdAndOwnerUserIdOrderByCreatedAtDescIdDesc(applicationId, owner);
    }

    @Transactional
    public ApplicationNote add(UUID owner, UUID applicationId, NoteRequests.Create request) {
        JobApplication application = lock(owner, applicationId);
        if (notes.countByApplicationIdAndOwnerUserId(applicationId, owner) >= MAX_NOTES) {
            throw ApiException.badRequest("An application can have at most " + MAX_NOTES + " notes");
        }
        Instant now = clock.instant();
        ApplicationNote note = notes.save(ApplicationNote.create(application, request.text(), now));
        applications.touch(applicationId, now);
        return note;
    }

    @Transactional
    public ApplicationNote update(UUID owner, UUID applicationId, UUID noteId, NoteRequests.Update request) {
        lock(owner, applicationId);
        ApplicationNote note = loadForChange(owner, applicationId, noteId, request.version());
        Instant now = clock.instant();
        if (note.update(request.text(), now)) {
            applications.touch(applicationId, now);
        }
        return notes.saveAndFlush(note);
    }

    @Transactional
    public void remove(UUID owner, UUID applicationId, UUID noteId, long version) {
        lock(owner, applicationId);
        notes.delete(loadForChange(owner, applicationId, noteId, version));
        applications.touch(applicationId, clock.instant());
    }

    // ------------------------------------------------------------------

    private JobApplication lock(UUID owner, UUID applicationId) {
        return applications.findForUpdate(applicationId, owner).orElseThrow(ApiException::notFound);
    }

    private ApplicationNote loadForChange(UUID owner, UUID applicationId, UUID noteId, Long expectedVersion) {
        ApplicationNote note = notes.findByIdAndApplicationIdAndOwnerUserId(noteId, applicationId, owner)
                .orElseThrow(ApiException::noteNotFound);
        if (!Objects.equals(note.getVersion(), expectedVersion)) {
            throw ApiException.staleVersion();
        }
        return note;
    }
}
