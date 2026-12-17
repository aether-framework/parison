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
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.content.document.service.LanguageAdoption;
import de.splatgames.parison.server.content.folder.service.FolderAccess;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.profile.service.ProfileRules;
import de.splatgames.parison.server.workspace.project.dto.ProjectViews;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;

/**
 * Keeps the languages a project's game ships in, and carries a change into every document that works in languages.
 *
 * <h2>Access</h2>
 * Reading needs the project role {@code VIEWER}, a change {@code ADMIN}; a user who is no member gets {@code 404}.
 * The documents an answer lists are only those in folders the person sees.
 *
 * <h2>A change</h2>
 * The new list is stored first, if the project still has the version the change is based on. Then every document whose
 * type works in languages takes the project's languages on, each in a transaction of its own, so one module's failure
 * or one document saved at the same moment never undoes the change of the project or of the other documents. A
 * document that changed at the same moment is tried again; one that still cannot take the languages on keeps its
 * own, and the answer says why. Removing a language from the project never removes it from a document: the document
 * then shows the difference.
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectLanguageStore
 * @see LanguageAdoption
 */
@Service
public class ProjectLanguageService {

    /**
     * How often a document saved at the same moment is tried again.
     */
    private static final int ATTEMPTS = 3;

    /**
     * Checks project access.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Stores the languages.
     */
    @NotNull
    private final ProjectLanguageStore store;

    /**
     * Carries languages into documents.
     */
    @NotNull
    private final LanguageAdoption adoption;

    /**
     * Leaves documents in hidden folders out of the answers.
     */
    @NotNull
    private final FolderAccess folders;

    /**
     * Creates the service.
     *
     * @param projects checks project access
     * @param store    stores the languages
     * @param adoption carries languages into documents
     * @param folders  leaves documents in hidden folders out of the answers
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectLanguageService(@NotNull final ProjectService projects,
                                  @NotNull final ProjectLanguageStore store,
                                  @NotNull final LanguageAdoption adoption,
                                  @NotNull final FolderAccess folders) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.store = Objects.requireNonNull(store, "store");
        this.adoption = Objects.requireNonNull(adoption, "adoption");
        this.folders = Objects.requireNonNull(folders, "folders");
    }

    /**
     * Returns the languages of a project and how its documents differ from them.
     *
     * @param projectId the project
     * @param user      the acting user, at least {@code VIEWER}
     * @return the overview
     * @throws ApiException with status 404 if the project does not exist or the user is no member
     */
    @NotNull
    public ProjectViews.LanguageOverview get(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final ProjectLanguageStore.Stored stored = this.store.read(projectId);
        final FolderLens lens = this.folders.lens(projectId, user);
        return overview(stored, this.adoption.states(projectId, stored.languages(), lens::sees), Map.of(), 0);
    }

    /**
     * Replaces the languages of a project and carries them into its documents.
     *
     * @param projectId       the project
     * @param source          the source language, or {@code null} for none
     * @param languages       every language, or {@code null} if the request has none
     * @param expectedVersion the version the change is based on, or {@code null} if the request has none
     * @param user            the acting user, at least {@code ADMIN}
     * @return the overview after the change, with the documents that could not take the languages on
     * @throws ApiException with status 403/404 per the access rules, 409 if the languages changed since
     *                      {@code expectedVersion}, 422 if the list or the version is missing, a tag is malformed or
     *                      repeated, the source is not in the list, or there are too many
     */
    @NotNull
    public ProjectViews.LanguageOverview set(@NotNull final UUID projectId,
                                             @Nullable final String source,
                                             @Nullable final List<String> languages,
                                             @Nullable final Long expectedVersion,
                                             @NotNull final UserEntity user) {
        final ProjectLanguages checked = check(source, languages);
        final long version = Names.requireVersion(expectedVersion);
        this.projects.require(projectId, user, ProjectRole.ADMIN);
        final ProjectLanguageStore.Stored stored = this.store.replace(projectId, checked, version, user);
        final Map<UUID, String> problems = new HashMap<>();
        int changed = 0;
        for (final LanguageAdoption.State state : this.adoption.states(projectId, checked)) {
            final LanguageAdoption.Adoption result = this.adopt(projectId, state.id(), checked, user);
            if (result.changed()) {
                changed++;
            }
            if (result.problem() != null) {
                problems.put(state.id(), result.problem());
            }
        }
        // Every document takes the languages on; the answer lists only those the person sees.
        final FolderLens lens = this.folders.lens(projectId, user);
        return overview(stored, this.adoption.states(projectId, checked, lens::sees), problems, changed);
    }

    /**
     * Carries the languages into one document, trying again while it changes at the same moment.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param languages  the languages
     * @param user       the acting user
     * @return what happened
     */
    @NotNull
    private LanguageAdoption.Adoption adopt(@NotNull final UUID projectId,
                                            @NotNull final UUID documentId,
                                            @NotNull final ProjectLanguages languages,
                                            @NotNull final UserEntity user) {
        for (int attempt = 1; attempt < ATTEMPTS; attempt++) {
            try {
                return this.adoption.adopt(projectId, documentId, languages, user);
            } catch (final ObjectOptimisticLockingFailureException exception) {
                // Someone saved the document at the same moment; read it again.
            }
        }
        try {
            return this.adoption.adopt(projectId, documentId, languages, user);
        } catch (final ObjectOptimisticLockingFailureException exception) {
            return new LanguageAdoption.Adoption(false, "The document was being changed at the same time, so it "
                    + "keeps its languages; save the project's languages again to add them");
        }
    }

    /**
     * Checks the languages of a request.
     *
     * @param source    the source language, or {@code null}
     * @param languages every language, or {@code null}
     * @return the languages
     * @throws ApiException with status 422 if they break a rule
     */
    @NotNull
    private static ProjectLanguages check(@Nullable final String source, @Nullable final List<String> languages) {
        if (languages == null) {
            throw ApiException.invalid("The languages are missing; send the list, empty for none");
        }
        for (final String language : languages) {
            if (language == null) {
                throw ApiException.invalid("A language is null; send BCP 47 tags such as en, ja or pt-BR");
            }
            ProfileRules.language(language);
        }
        if (source == null && !languages.isEmpty()) {
            throw ApiException.invalid("The source language is missing; name the language the texts are first "
                    + "written in, one of the list");
        }
        try {
            return new ProjectLanguages(Optional.ofNullable(source), languages);
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid(Objects.requireNonNull(exception.getMessage(), "message"));
        }
    }

    /**
     * Builds the overview.
     *
     * @param stored   the stored languages
     * @param states   the documents that work in languages
     * @param problems why some documents did not take the languages on, by document
     * @param changed  how many documents the change updated
     * @return the overview
     */
    @NotNull
    private static ProjectViews.LanguageOverview overview(@NotNull final ProjectLanguageStore.Stored stored,
                                                          @NotNull final List<LanguageAdoption.State> states,
                                                          @NotNull final Map<UUID, String> problems,
                                                          final int changed) {
        final ProjectViews.Languages languages = new ProjectViews.Languages(
                stored.languages().source().orElse(null), stored.languages().languages(), stored.version());
        return new ProjectViews.LanguageOverview(languages, states.stream()
                .map(state -> new ProjectViews.LanguageDocument(state.id(), state.module(), state.type(),
                        state.name(), state.languages(), state.missing(), state.extra(),
                        problems.getOrDefault(state.id(), state.problem())))
                .toList(), changed);
    }
}
