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

package de.splatgames.parison.server.identity.profile.service;

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.profile.persistence.PreferenceSetEntity;
import de.splatgames.parison.server.identity.profile.persistence.PreferenceSetRepository;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Keeps people's preferences by namespace: per project, for every project, or per document.
 *
 * <h2>Scopes</h2>
 * Project preferences say how a person works in one project, those for every project how they work anywhere, and
 * document preferences how they look at one document, such as the layers of a map they keep hidden. A document's
 * preferences go with the document.
 *
 * <h2>Namespaces</h2>
 * Each namespace is the preferences of one owner: {@value ProfileRules#SHELL} for the shell's own, and a module id for
 * a module's. A request names the module that writes, and a module writes only its own namespace; under the trust
 * model of installed modules that is enough to keep one module from overwriting another's preferences by mistake.
 *
 * <h2>Values</h2>
 * A namespace holds one JSON object. A change merges the keys it sends into it: a key with a value replaces that key,
 * a key with {@code null} removes it, and keys it does not send stay. The stored object, written compact, is at most
 * {@value #MAX_BYTES} bytes; a change that would make it larger is refused with {@code 413}. Preferences decide what
 * a person sees first and how; they are never permissions, and the server reads none of them.
 *
 * <h2>Access</h2>
 * Everyone reads and writes only their own preferences. Project preferences need the project role {@code VIEWER}; a
 * user who is no member gets {@code 404}. Document preferences also need sight of the document: one in a folder hidden
 * from the user reads as missing, {@code 404}.
 *
 * <p>The service is thread-safe. Two changes of one namespace at the same moment are applied one after the other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class PreferenceService {

    /**
     * The largest stored object of one namespace, in UTF-8 bytes of compact JSON.
     */
    public static final int MAX_BYTES = 16 * 1024;

    /**
     * The longest key of a preference.
     */
    public static final int MAX_KEY_LENGTH = 128;

    /**
     * How often a change is tried when another change of the same namespace wins the race.
     */
    private static final int ATTEMPTS = 4;

    /**
     * Builds the stored objects.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Stores the preferences.
     */
    @NotNull
    private final PreferenceSetRepository sets;

    /**
     * Checks project access.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Finds the documents of document preferences.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Judges whether a person sees a document's folder.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Tells whether the user may read a document, module rules included.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Runs each attempt of a change in its own transaction.
     */
    @NotNull
    private final TransactionTemplate transaction;

    /**
     * The source of timestamps and row ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param sets         stores the preferences
     * @param projects     checks project access
     * @param documents    finds the documents of document preferences
     * @param folders      judges whether a person sees a document's folder
     * @param guard        judges whether a person may read a document, module rules included
     * @param transactions begins the transactions of changes
     * @param clock        the source of timestamps and row ids
     * @throws NullPointerException if an argument is {@code null}
     */
    public PreferenceService(@NotNull final PreferenceSetRepository sets,
                             @NotNull final ProjectService projects,
                             @NotNull final DocumentRepository documents,
                             @NotNull final FolderService folders,
                             @NotNull final DocumentGuard guard,
                             @NotNull final PlatformTransactionManager transactions,
                             @NotNull final Clock clock) {
        this.sets = Objects.requireNonNull(sets, "sets");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.transaction = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns every namespace of the user's preferences in one scope.
     *
     * @param projectId the project, or {@code null} for the preferences in every project
     * @param user      the acting user
     * @return one object per namespace, ordered by namespace
     * @throws ApiException with status 404 if the project does not exist or the user is no member
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public Map<String, JsonNode> all(@Nullable final UUID projectId, @NotNull final UserEntity user) {
        if (projectId != null) {
            this.projects.require(projectId, user, ProjectRole.VIEWER);
        }
        return this.read(PreferenceSetEntity.scopeKey(projectId), user);
    }

    /**
     * Returns every namespace of the user's preferences of one document.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user
     * @return one object per namespace, ordered by namespace
     * @throws ApiException with status 404 if the project does not exist, the user is no member, or the document does
     *                      not exist in the project or is in a folder hidden from the user
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public Map<String, JsonNode> allOfDocument(@NotNull final UUID projectId,
                                               @NotNull final UUID documentId,
                                               @NotNull final UserEntity user) {
        this.requireDocument(projectId, documentId, user);
        return this.read(PreferenceSetEntity.documentScopeKey(documentId), user);
    }

    /**
     * Reads every namespace of one scope.
     *
     * @param scopeKey the scope key
     * @param user     the acting user
     * @return one object per namespace, ordered by namespace
     */
    @NotNull
    @Unmodifiable
    private Map<String, JsonNode> read(@NotNull final String scopeKey, @NotNull final UserEntity user) {
        final Map<String, JsonNode> namespaces = new LinkedHashMap<>();
        for (final PreferenceSetEntity set : this.sets.findByUserIdAndScopeKeyOrderByNamespaceAsc(user.id(),
                scopeKey)) {
            final JsonNode value = JsonText.read(set.value());
            // A namespace with nothing in it reads as absent; its row only remembers when its settings went.
            if (!value.isObject() || !value.isEmpty()) {
                namespaces.put(set.namespace(), value);
            }
        }
        return Collections.unmodifiableMap(namespaces);
    }

    /**
     * Checks that the user sees a document: a member of its project, the document in a folder they see, and of a
     * module no rule hides from them, so a hidden document answers exactly as a missing one.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user
     * @throws ApiException with status 404 if the project or the document does not exist or is hidden from the user
     */
    private void requireDocument(@NotNull final UUID projectId,
                                 @NotNull final UUID documentId,
                                 @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final DocumentEntity document = this.documents.findByIdAndProjectId(documentId, projectId)
                .orElseThrow(() -> ApiException.notFound("Project " + projectId + " has no document " + documentId));
        if (!this.folders.lens(projectId, user).sees(document.folderId())
                || !this.guard.access(projectId, user).may(Action.READ, DocumentGuard.place(document))) {
            throw ApiException.notFound("Project " + projectId + " has no document " + documentId);
        }
    }

    /**
     * Merges a change into one namespace of the user's preferences.
     *
     * @param projectId the project, or {@code null} for the preferences in every project
     * @param namespace the namespace
     * @param module    the module the request says it writes for, or {@code null} if it names none
     * @param patch     the keys to set, with {@code null} for those to remove
     * @param user      the acting user
     * @return the namespace's object after the change
     * @throws ApiException with status 403 if {@code module} is not the namespace, 404 if the project does not exist
     *                      or the user is no member, 413 if the object would grow beyond {@value #MAX_BYTES} bytes,
     *                      422 if the namespace is malformed, the change is no JSON object or a key is empty or too
     *                      long
     */
    @NotNull
    public JsonNode patch(@Nullable final UUID projectId,
                          @NotNull final String namespace,
                          @Nullable final String module,
                          @Nullable final JsonNode patch,
                          @NotNull final UserEntity user) {
        return this.patch(projectId, namespace, module, patch, null, user);
    }

    /**
     * Merges a change made a while ago into one namespace of the user's preferences; a key whose last change is newer
     * than the change keeps its value.
     *
     * @param projectId the project, or {@code null} for the preferences in every project
     * @param namespace the namespace
     * @param module    the module the request says it writes for, or {@code null} if it names none
     * @param patch     the keys to set, with {@code null} for those to remove
     * @param age       how many milliseconds ago the change was made, or {@code null} for now
     * @param user      the acting user
     * @return the namespace's object after the change
     * @throws ApiException with status 403 if {@code module} is not the namespace, 404 if the project does not exist
     *                      or the user is no member, 413 if the object would grow beyond {@value #MAX_BYTES} bytes,
     *                      422 if the namespace is malformed, the change is no JSON object, a key is empty or too
     *                      long, or the age is negative
     */
    @NotNull
    public JsonNode patch(@Nullable final UUID projectId,
                          @NotNull final String namespace,
                          @Nullable final String module,
                          @Nullable final JsonNode patch,
                          @Nullable final Long age,
                          @NotNull final UserEntity user) {
        this.check(namespace, module, patch);
        final long at = this.changedAt(age);
        if (projectId != null) {
            this.projects.require(projectId, user, ProjectRole.VIEWER);
        }
        return this.change(projectId, null, namespace, Objects.requireNonNull(patch, "patch"), at, user);
    }

    /**
     * Returns when a change was made.
     *
     * @param age how many milliseconds ago, or {@code null} for now
     * @return the time in epoch milliseconds
     * @throws ApiException with status 422 if the age is negative
     */
    private long changedAt(@Nullable final Long age) {
        if (age != null && age < 0) {
            throw ApiException.invalid("The change's age is " + age + " milliseconds; send how long ago it was made, "
                    + "0 or more");
        }
        return this.clock.millis() - (age == null ? 0 : age);
    }

    /**
     * Merges a change into one namespace of the user's preferences of one document.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param namespace  the namespace
     * @param module     the module the request says it writes for, or {@code null} if it names none
     * @param patch      the keys to set, with {@code null} for those to remove; objects merge into objects
     * @param age        how many milliseconds ago the change was made, or {@code null} for now
     * @param user       the acting user
     * @return the namespace's object after the change
     * @throws ApiException with status 403 if {@code module} is not the namespace, 404 if the project or the document
     *                      does not exist or is hidden from the user, 413 if the object would grow beyond
     *                      {@value #MAX_BYTES} bytes, 422 if the namespace is malformed, the change is no JSON object,
     *                      a key is empty or too long or the age is negative, 409
     *                      {@link ProblemType#MODULE_MISSING} if the namespace is neither the shell's nor that of a
     *                      module turned on in the project
     */
    @NotNull
    public JsonNode patchOfDocument(@NotNull final UUID projectId,
                                    @NotNull final UUID documentId,
                                    @NotNull final String namespace,
                                    @Nullable final String module,
                                    @Nullable final JsonNode patch,
                                    @Nullable final Long age,
                                    @NotNull final UserEntity user) {
        this.check(namespace, module, patch);
        final long at = this.changedAt(age);
        this.requireDocument(projectId, documentId, user);
        // Each module turned on may keep a person's view of each document; nothing else may, so a document's
        // preferences stay bounded by the project's modules.
        if (!ProfileRules.SHELL.equals(namespace) && !this.projects.uses(projectId, namespace)) {
            throw ApiException.conflict(ProblemType.MODULE_MISSING, "The module " + namespace + " is not turned on "
                    + "in this project; only the shell and the project's modules keep preferences of a document");
        }
        try {
            return this.change(projectId, documentId, namespace, Objects.requireNonNull(patch, "patch"), at, user);
        } catch (final DataIntegrityViolationException exception) {
            // The document went while the change was written: answer as for a document that is gone.
            this.requireDocument(projectId, documentId, user);
            throw exception;
        }
    }

    /**
     * Applies a checked change, trying again when another change of the same namespace wins the race.
     *
     * @param projectId  the project, or {@code null}
     * @param documentId the document, or {@code null}
     * @param namespace  the namespace
     * @param patch      the change, a JSON object
     * @param at         when the change was made, in epoch milliseconds
     * @param user       the acting user
     * @return the namespace's object after the change
     * @throws ApiException with status 413 if the object would grow too large
     */
    @NotNull
    private JsonNode change(@Nullable final UUID projectId,
                            @Nullable final UUID documentId,
                            @NotNull final String namespace,
                            @NotNull final JsonNode patch,
                            final long at,
                            @NotNull final UserEntity user) {
        RuntimeException lost = null;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            try {
                return Objects.requireNonNull(this.transaction.execute(status -> this.merge(projectId, documentId,
                        namespace, patch, at, user)));
            } catch (final DataIntegrityViolationException | ObjectOptimisticLockingFailureException exception) {
                lost = exception;
            }
        }
        throw Objects.requireNonNull(lost, "lost");
    }

    /**
     * Checks a change before any access: the namespace, the module that writes, and the keys.
     *
     * @param namespace the namespace
     * @param module    the module the request says it writes for, or {@code null}
     * @param patch     the change, or {@code null}
     * @throws ApiException with status 403 if {@code module} is not the namespace, 422 if the namespace is malformed,
     *                      the change is no JSON object or a key is empty or too long
     */
    private void check(@NotNull final String namespace, @Nullable final String module, @Nullable final JsonNode patch) {
        ProfileRules.namespace(namespace);
        if (module == null) {
            throw ApiException.forbidden("The request does not say which module writes; send the module id, or "
                    + "\"" + ProfileRules.SHELL + "\" for the shell, in the Parison-Module header");
        }
        if (!module.equals(namespace)) {
            throw ApiException.forbidden("The module " + module + " may write only its own preferences, not those "
                    + "of " + namespace);
        }
        if (patch == null || !patch.isObject()) {
            throw ApiException.invalid("The change is no JSON object; send the keys to set, with null for those "
                    + "to remove");
        }
        for (final String key : patch.propertyNames()) {
            if (key.isEmpty() || key.length() > MAX_KEY_LENGTH) {
                throw ApiException.invalid("A preference key has " + key.length() + " characters; use 1 to "
                        + MAX_KEY_LENGTH);
            }
        }
    }

    /**
     * Merges a change into a namespace in the current transaction.
     *
     * @param projectId  the project, or {@code null}
     * @param documentId the document, or {@code null}
     * @param namespace  the namespace
     * @param patch      the change, a JSON object
     * @param at         when the change was made, in epoch milliseconds
     * @param user       the acting user
     * @return the object after the change
     * @throws ApiException with status 404 if the document is gone, 413 if the object would grow too large
     */
    @NotNull
    private JsonNode merge(@Nullable final UUID projectId,
                           @Nullable final UUID documentId,
                           @NotNull final String namespace,
                           @NotNull final JsonNode patch,
                           final long at,
                           @NotNull final UserEntity user) {
        // A document's preferences go to the trash with it and come back with it. The lock keeps this change out of
        // the moment between the copy into the trash and the deletion, where it would be lost.
        if (documentId != null && this.documents.lockRow(documentId).isEmpty()) {
            throw ApiException.notFound("Project " + projectId + " has no document " + documentId);
        }
        final Optional<PreferenceSetEntity> existing = this.sets.findByUserIdAndScopeKeyAndNamespace(user.id(),
                documentId == null ? PreferenceSetEntity.scopeKey(projectId)
                        : PreferenceSetEntity.documentScopeKey(documentId), namespace);
        final ObjectNode merged = existing.map(set -> JsonText.read(set.value()))
                .filter(JsonNode::isObject).map(node -> (ObjectNode) node.deepCopy())
                .orElseGet(MAPPER::createObjectNode);
        final ObjectNode changes = existing.map(PreferenceSetEntity::changes).map(JsonText::read)
                .filter(JsonNode::isObject).map(node -> (ObjectNode) node.deepCopy())
                .orElseGet(MAPPER::createObjectNode);
        // A document's preferences merge deep, so two devices that change different settings keep both changes.
        PreferenceMerge.apply(merged, patch, documentId != null, changes, at, this.clock.millis());
        final int size = JsonText.size(merged);
        if (size > MAX_BYTES) {
            throw ApiException.tooLarge("The preferences of " + namespace + " would take " + size + " bytes; the "
                    + "limit is " + MAX_BYTES + " per namespace. Keep less, or store large data in a document");
        }
        // An emptied namespace keeps its row while it still knows when its settings were removed: a change written
        // before the removal that arrives after it must lose to it.
        final boolean nothing = merged.isEmpty() && changes.isEmpty();
        if (existing.isPresent()) {
            if (nothing) {
                this.sets.delete(existing.get());
                this.sets.flush();
            } else {
                existing.get().replace(JsonText.write(merged), JsonText.write(changes), this.clock.instant());
                this.sets.saveAndFlush(existing.get());
            }
        } else if (!nothing) {
            final PreferenceSetEntity created = new PreferenceSetEntity(UUID.fromString(OrderedIds.next(this.clock)),
                    user.id(), projectId, documentId, namespace, JsonText.write(merged), this.clock.instant());
            created.replace(JsonText.write(merged), JsonText.write(changes), this.clock.instant());
            this.sets.saveAndFlush(created);
        }
        return merged;
    }
}
