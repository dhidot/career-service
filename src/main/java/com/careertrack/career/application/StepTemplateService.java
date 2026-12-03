package com.careertrack.career.application;

import com.careertrack.career.common.ApiException;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Step templates of one user. Creates and edits take a per-owner lock, so
 * the template limit and unique names hold under concurrent requests.
 */
@Service
@RequiredArgsConstructor
public class StepTemplateService {

    public static final int MAX_TEMPLATES = 20;

    private static final UUID NONE = new UUID(0, 0);

    private final StepTemplateRepository templates;
    private final EntityManager entityManager;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<StepTemplate> list(UUID owner) {
        return templates.findAllOf(owner);
    }

    @Transactional
    public StepTemplate create(UUID owner, StepTemplateRequests.Create request) {
        templates.lockOwner(owner.toString());
        if (templates.countByOwnerUserId(owner) >= MAX_TEMPLATES) {
            throw ApiException.badRequest("You can have at most " + MAX_TEMPLATES + " templates");
        }
        String name = request.name().strip();
        requireFreeName(owner, name, NONE);
        StepTemplate template = StepTemplate.create(owner, name, trimmed(request.stepNames()), clock.instant());
        // Not save(): with an assigned id and a primitive version it merges,
        // and merging a new entity with a collection stores version 1 while
        // the response says 0.
        entityManager.persist(template);
        return template;
    }

    @Transactional
    public StepTemplate update(UUID owner, UUID id, StepTemplateRequests.Update request) {
        templates.lockOwner(owner.toString());
        StepTemplate template = loadForChange(owner, id, request.version());
        String name = request.name().strip();
        requireFreeName(owner, name, id);
        template.update(name, trimmed(request.stepNames()), clock.instant());
        return templates.saveAndFlush(template);
    }

    @Transactional
    public void remove(UUID owner, UUID id, long version) {
        templates.lockOwner(owner.toString());
        templates.delete(loadForChange(owner, id, version));
    }

    private StepTemplate loadForChange(UUID owner, UUID id, Long expectedVersion) {
        StepTemplate template = templates.findByIdAndOwnerUserId(id, owner)
                .orElseThrow(ApiException::templateNotFound);
        if (!Objects.equals(template.getVersion(), expectedVersion)) {
            throw ApiException.staleTemplate();
        }
        return template;
    }

    private void requireFreeName(UUID owner, String name, UUID except) {
        if (templates.nameTaken(owner, name, except)) {
            throw ApiException.badRequest("You already have a template with this name");
        }
    }

    private static List<String> trimmed(List<String> names) {
        return names.stream().map(String::strip).toList();
    }
}
