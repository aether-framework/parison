/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.parison.server.workspace.project.service;

import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectLanguageSetEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectLanguageSetRepository;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads and replaces the stored languages of a project, without access checks.
 *
 * <p>The version a client sees is 0 while the project never named languages and one more than the row's optimistic
 * lock afterwards, so a client that read "no languages" cannot overwrite languages someone named in the meantime.
 * The document feature reads the languages here when it creates a document; {@link ProjectLanguageService} checks
 * access and carries a change into the documents.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ProjectLanguageStore {

    /**
     * Stores the languages.
     */
    @NotNull
    private final ProjectLanguageSetRepository sets;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the store.
     *
     * @param sets  stores the languages
     * @param clock the source of timestamps
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectLanguageStore(@NotNull final ProjectLanguageSetRepository sets, @NotNull final Clock clock) {
        this.sets = Objects.requireNonNull(sets, "sets");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the languages of a project.
     *
     * @param projectId the project
     * @return the languages with their version; none with version 0 if the project never named any
     */
    @NotNull
    @Transactional(readOnly = true)
    public Stored read(@NotNull final UUID projectId) {
        return this.sets.findById(Objects.requireNonNull(projectId, "projectId")).map(ProjectLanguageStore::stored)
                .orElse(new Stored(ProjectLanguages.none(), 0));
    }

    /**
     * Replaces the languages of a project if they still have the version the change is based on.
     *
     * @param projectId the project
     * @param languages the new languages
     * @param expected  the version the change is based on
     * @param user      the acting user
     * @return the stored languages with their new version
     * @throws ApiException with status 409 if the languages changed since {@code expected}
     */
    @NotNull
    @Transactional
    public Stored replace(@NotNull final UUID projectId,
                          @NotNull final ProjectLanguages languages,
                          final long expected,
                          @NotNull final UserEntity user) {
        final Optional<ProjectLanguageSetEntity> existing = this.sets.findById(projectId);
        final long current = existing.map(set -> set.version() + 1).orElse(0L);
        if (current != expected) {
            throw conflict(current, expected);
        }
        final String source = languages.source().orElse(null);
        final String list = JsonText.writeStrings(languages.languages());
        final ProjectLanguageSetEntity set;
        if (existing.isPresent()) {
            set = existing.get();
            set.change(source, list, this.clock.instant(), user.id());
        } else {
            set = new ProjectLanguageSetEntity(projectId, source, list, this.clock.instant(), user.id());
        }
        try {
            return stored(this.sets.saveAndFlush(set));
        } catch (final ObjectOptimisticLockingFailureException | DataIntegrityViolationException exception) {
            throw conflict(current + 1, expected);
        }
    }

    /**
     * Reads a stored row.
     *
     * @param set the row
     * @return the languages with the version a client sees
     */
    @NotNull
    private static Stored stored(@NotNull final ProjectLanguageSetEntity set) {
        final List<String> languages = Objects.requireNonNull(JsonText.readStrings(set.languages()), "languages");
        return new Stored(new ProjectLanguages(Optional.ofNullable(set.sourceLanguage()), languages),
                set.version() + 1);
    }

    /**
     * Describes a change based on an outdated version.
     *
     * @param current  the current version
     * @param expected the version the change was based on
     * @return the {@code 409} to throw
     */
    @NotNull
    private static ApiException conflict(final long current, final long expected) {
        return ApiException.conflict("The project's languages were changed in the meantime (version " + current
                + ", expected " + expected + "); reload them and try again");
    }

    /**
     * The languages of a project with the version to send with a change.
     *
     * @param languages the languages
     * @param version   the version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Stored(@NotNull ProjectLanguages languages, long version) {
    }
}
