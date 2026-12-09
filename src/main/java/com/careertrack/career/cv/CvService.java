package com.careertrack.career.cv;

import com.careertrack.career.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * One CV per user. The limits keep storage inside R2's free allowance, and
 * traffic inside the server's free outgoing data, even if every limit is
 * reached every day (200 uploads and 1,000 downloads of 2 MB: about 74 GB a month).
 *
 * <p>Storage calls happen outside database transactions. A new file is first
 * written down as "to delete" and only taken off that list together with
 * saving the CV, so a crash at any point leaves no unknown file.
 */
@Service
public class CvService {

    static final int UPLOADS_PER_USER = 5;
    static final int UPLOADS_ALL = 200;
    static final int DOWNLOADS_PER_USER = 20;
    static final int DOWNLOADS_ALL = 1_000;
    static final long MAX_STORED_BYTES = 9_000_000_000L;

    /** Far longer than an upload can take, so the job never deletes a file being uploaded. */
    static final Duration UPLOAD_GRACE = Duration.ofHours(1);

    private static final String UPLOAD = "UPLOAD";
    private static final String DOWNLOAD = "DOWNLOAD";
    private static final int CLEANUP_BATCH = 50;

    private static final Logger log = LoggerFactory.getLogger(CvService.class);

    record Download(String fileName, byte[] content) {
    }

    private final CvRepository cvs;
    private final CvStorage storage;
    private final TransactionTemplate transactions;
    private final Clock clock;

    CvService(CvRepository cvs, CvStorage storage, TransactionTemplate transactions, Clock clock) {
        this.cvs = cvs;
        this.storage = storage;
        this.transactions = transactions;
        this.clock = clock;
    }

    Optional<CvResponse> find(UUID owner) {
        return cvs.find(owner).map(CvRepository.Cv::response);
    }

    /** Counts one upload. Called before the body is read, so failed attempts count too. */
    void startUpload(UUID owner) {
        requireStorage();
        useQuota(owner, UPLOAD, UPLOADS_PER_USER, UPLOADS_ALL);
    }

    /** Stores the file and replaces the previous one. */
    CvResponse upload(UUID owner, String rawName, byte[] content) {
        if (content.length > CvRules.MAX_BYTES) {
            throw tooLarge();
        }
        CvRules.requirePdf(content);

        // Random, so a key says nothing about its owner.
        String key = "cv/" + UUID.randomUUID();
        transactions.executeWithoutResult(tx -> {
            cvs.lock("storage");
            if (cvs.storedBytes() + content.length > MAX_STORED_BYTES) {
                log.warn("CV storage limit reached");
                throw unavailable("CV storage is full. Please try again later.");
            }
            cvs.addPending(key, content.length, clock.instant().plus(UPLOAD_GRACE));
        });

        callStorage(() -> {
            storage.put(key, content);
            return null;
        });

        Instant now = clock.instant();
        CvRepository.Cv cv = new CvRepository.Cv(owner, UUID.randomUUID(), key, CvRules.cleanName(rawName),
                content.length, AwsV4Signer.sha256(content), now);
        transactions.executeWithoutResult(tx -> {
            cvs.lock(owner.toString());
            if (!cvs.removePending(key)) {
                throw unavailable("The upload took too long. Please try again.");
            }
            cvs.find(owner).ifPresent(old -> cvs.addPending(old.objectKey(), old.sizeBytes(), now));
            cvs.save(cv);
        });
        cleanUp();
        return cv.response();
    }

    Download download(UUID owner) {
        requireStorage();
        CvRepository.Cv cv = cvs.find(owner).orElseThrow(CvService::notFound);
        useQuota(owner, DOWNLOAD, DOWNLOADS_PER_USER, DOWNLOADS_ALL);
        byte[] content = callStorage(() -> storage.get(cv.objectKey()));
        if (!AwsV4Signer.sha256(content).equals(cv.sha256())) {
            log.error("stored CV {} does not match its checksum", cv.id());
            throw unavailable("Your CV could not be read. Please try again later.");
        }
        return new Download(cv.fileName(), content);
    }

    /** {@code id} is the CV the user saw, so a newer one is never deleted by mistake. */
    void remove(UUID owner, UUID id) {
        transactions.executeWithoutResult(tx -> {
            cvs.lock(owner.toString());
            CvRepository.Cv cv = cvs.find(owner).orElseThrow(CvService::notFound);
            if (!cv.id().equals(id)) {
                throw new ApiException(HttpStatus.CONFLICT, "Your CV was changed elsewhere. Reload and try again.");
            }
            cvs.addPending(cv.objectKey(), cv.sizeBytes(), clock.instant());
            cvs.remove(owner);
        });
        cleanUp();
    }

    /**
     * Account deletion: forgets the user's CV and deletes the file now, or on
     * the next cleanup run if storage does not answer. Safe to call twice.
     */
    public void forget(UUID owner) {
        transactions.executeWithoutResult(tx -> {
            cvs.lock(owner.toString());
            cvs.find(owner).ifPresent(cv -> {
                cvs.addPending(cv.objectKey(), cv.sizeBytes(), clock.instant());
                cvs.remove(owner);
            });
        });
        cleanUp();
    }

    /** Deletes files nothing points to. Deleting twice is harmless, so no lock is needed. */
    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT1M")
    void cleanUp() {
        if (!storage.available()) {
            return;
        }
        try {
            for (String key : cvs.duePending(clock.instant(), CLEANUP_BATCH)) {
                storage.delete(key);
                cvs.removePending(key);
            }
        } catch (RuntimeException e) {
            // Stays on the list; the next run tries again.
            log.warn("CV cleanup failed, will retry: {}", e.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "P1D", initialDelayString = "PT5M")
    void purgeUsage() {
        cvs.purgeUsageBefore(today().minusDays(2));
    }

    private void useQuota(UUID owner, String kind, int perUser, int all) {
        transactions.executeWithoutResult(tx -> {
            if (!cvs.use(owner.toString(), kind, today(), perUser)) {
                throw tooMany(kind.equals(UPLOAD)
                        ? "You can upload a CV at most " + perUser + " times a day."
                        : "You can download your CV at most " + perUser + " times a day.");
            }
            if (!cvs.use("all", kind, today(), all)) {
                log.warn("daily CV {} limit for all users reached", kind);
                throw tooMany("The daily limit of this service was reached. Please try again tomorrow.");
            }
        });
    }

    private void requireStorage() {
        if (!storage.available()) {
            throw unavailable("CV storage is not available yet.");
        }
    }

    private static <T> T callStorage(Supplier<T> call) {
        try {
            return call.get();
        } catch (CvStorage.StorageException e) {
            log.error("{}", e.getMessage());
            throw unavailable("CV storage is temporarily unavailable. Please try again.");
        }
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    static ApiException tooLarge() {
        return new ApiException(HttpStatus.valueOf(413), "The file is larger than 2 MB");
    }

    static ApiException tooMany(String message) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, message);
    }

    static ApiException unavailable(String message) {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, message);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "CV not found");
    }
}
