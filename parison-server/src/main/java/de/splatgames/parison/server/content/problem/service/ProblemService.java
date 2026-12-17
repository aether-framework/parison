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

package de.splatgames.parison.server.content.problem.service;

import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.problem.dto.ProblemViews;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore.Listed;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore.Stored;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Answers the problems of a project or of one document, as a person or an agent may see them.
 *
 * <p>Two kinds of problems are joined: those the checks of modules found in their last runs, and the broken
 * references the core finds at the moment of asking. Nothing of a document the asker cannot see appears: no problem
 * lying in it, and no name of it in another problem's message: a check names other documents only through mentions,
 * and each reader reads them filled with what that reader may see. A reference to a hidden document reads exactly
 * like a reference to a missing one, so the answer does not tell the two apart.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProblemService {

    /**
     * The code of a reference whose target document is missing or hidden.
     */
    public static final String MISSING_TARGET = "missing-target";

    /**
     * The code of a reference whose target document no longer holds the element it names.
     */
    public static final String MISSING_ELEMENT = "missing-element";

    /**
     * The stored problems and the documents.
     */
    @NotNull
    private final ProblemStore store;

    /**
     * Finds broken references.
     */
    @NotNull
    private final BrokenReferences broken;

    /**
     * Runs the checks of modules.
     */
    @NotNull
    private final ProblemChecks checks;

    /**
     * Decides what an actor may read.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Checks membership in projects.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Creates the service.
     *
     * @param store  the stored problems and the documents
     * @param broken finds broken references
     * @param checks runs the checks of modules
     * @param guard    decides what an actor may read
     * @param projects checks membership in projects
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProblemService(@NotNull final ProblemStore store,
                          @NotNull final BrokenReferences broken,
                          @NotNull final ProblemChecks checks,
                          @NotNull final DocumentGuard guard,
                          @NotNull final ProjectService projects) {
        this.store = Objects.requireNonNull(store, "store");
        this.broken = Objects.requireNonNull(broken, "broken");
        this.checks = Objects.requireNonNull(checks, "checks");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.projects = Objects.requireNonNull(projects, "projects");
    }

    /**
     * Lists the problems of a project, or of one of its documents, as a person sees them.
     *
     * @param projectId  the project
     * @param documentId the document, or {@code null} for every document
     * @param user       the person
     * @return the problems
     * @throws ApiException with status 404 if the project does not exist, the person is no member, or the document is
     *                      missing or hidden from the person
     */
    @NotNull
    @Transactional(readOnly = true)
    public ProblemViews.Listing list(@NotNull final UUID projectId,
                                     @Nullable final UUID documentId,
                                     @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        return this.list(projectId, this.guard.access(projectId, user), documentId).orElseThrow(() ->
                ApiException.notFound("Project " + projectId + " has no document " + documentId));
    }

    /**
     * Lists the problems of a project, or of one of its documents, as an actor sees them. When a check is behind what
     * is stored, a pass of the project's checks is asked for and the answer says it is still checking.
     *
     * @param projectId  the project
     * @param access     what the actor may do in the project
     * @param documentId the document, or {@code null} for every document
     * @return the problems, or empty if a document was named that is missing or that the actor cannot see
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<ProblemViews.Listing> list(@NotNull final UUID projectId,
                                               @NotNull final EffectiveAccess access,
                                               @Nullable final UUID documentId) {
        final Map<UUID, Listed> documents = new HashMap<>();
        this.store.documents(projectId).forEach(document -> documents.put(document.id(), document));
        final Map<UUID, Boolean> seen = new HashMap<>();
        final Predicate<Listed> sees = document -> seen.computeIfAbsent(document.id(), id -> this.guard.allows(
                access, DocumentGuard.place(projectId, id, document.moduleId(), document.typeName(),
                        document.folderId()), Action.READ));
        if (documentId != null && (!documents.containsKey(documentId) || !sees.test(documents.get(documentId)))) {
            return Optional.empty();
        }
        final ProblemChecks.Status status = this.checks.status(projectId);
        if (status.stale()) {
            this.checks.request(projectId);
        }
        final List<ProblemViews.Item> items = new ArrayList<>();
        for (final Stored stored : this.store.problems(projectId, documentId)) {
            final Listed document = documents.get(stored.documentId());
            if (document == null || !status.sources().contains(stored.run().source()) || !sees.test(document)) {
                continue;
            }
            final Optional<String> message = ProblemMentions.render(stored.message(), stored.mentions(), id -> {
                final Listed mentioned = documents.get(parse(id));
                return mentioned != null && sees.test(mentioned);
            });
            if (message.isEmpty()) {
                continue;
            }
            final Map<String, String> translations = ProblemTranslations.render(stored.translations(),
                    stored.mentions(), id -> {
                        final Listed mentioned = documents.get(parse(id));
                        return mentioned != null && sees.test(mentioned);
                    });
            items.add(new ProblemViews.Item(ProblemChecks.moduleOf(stored.run().source()), stored.code(),
                    stored.severity().toLowerCase(Locale.ROOT), message.get(), translations, document.id(),
                    document.name(), null, stored.path(), fixes(stored.fixes()), stored.documentVersion(),
                    stored.computedAt()));
        }
        for (final BrokenReferences.Broken reference : this.broken.find(projectId, documents, sees, documentId)) {
            final Listed document = documents.get(reference.row().documentId());
            final Listed target = reference.target();
            final String part = reference.row().partKey().startsWith("@") ? null : reference.row().partKey();
            items.add(target == null
                    ? new ProblemViews.Item(ProblemViews.CORE, MISSING_TARGET, "error", "Points to something that "
                    + "is missing or that you cannot see.", Map.of("de", "Verweist auf etwas, das fehlt oder das du "
                    + "nicht sehen kannst.", "ja", "存在しないか、表示できないものを指しています。"), document.id(),
                    document.name(), part, reference.row().path(), List.of(), document.version(), null)
                    : new ProblemViews.Item(ProblemViews.CORE, MISSING_ELEMENT, "error", "Points to \""
                    + reference.element() + "\" in " + target.name() + ", which no longer holds it.", Map.of("de",
                    "Verweist auf „" + reference.element() + "“ in " + target.name() + "; dort gibt es das nicht "
                    + "mehr.", "ja", target.name() + " の「" + reference.element() + "」を指していますが、もう"
                    + "ありません。"), document.id(), document.name(), part, reference.row().path(), List.of(),
                    document.version(), null));
        }
        items.sort(Comparator.comparing(ProblemViews.Item::documentName).thenComparing(ProblemViews.Item::documentId)
                .thenComparing(item -> item.source().equals(ProblemViews.CORE) ? "" : item.source()));
        return Optional.of(new ProblemViews.Listing(items, status.stale()));
    }

    /**
     * Reads a document id a mention names.
     *
     * @param id the id as text
     * @return the id, or {@code null} if it is no document id of Parison's
     */
    @Nullable
    private static UUID parse(@NotNull final String id) {
        try {
            return UUID.fromString(id);
        } catch (final IllegalArgumentException notOurs) {
            return null;
        }
    }

    /**
     * Reads the stored fixes of a problem.
     *
     * @param text the fixes as JSON text, or {@code null} for none
     * @return the fixes
     */
    @NotNull
    private static List<ProblemViews.Fix> fixes(@Nullable final String text) {
        if (text == null) {
            return List.of();
        }
        final List<ProblemViews.Fix> fixes = new ArrayList<>();
        for (final JsonNode fix : JsonText.read(text)) {
            final JsonNode input = fix.get("input");
            fixes.add(new ProblemViews.Fix(fix.get("title").asString(), fix.get("action").asString(),
                    input == null || input.isNull() ? null : JsonText.write(input)));
        }
        return fixes;
    }
}
