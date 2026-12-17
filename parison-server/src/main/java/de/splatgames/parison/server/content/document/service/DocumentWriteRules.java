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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.document.write.ProjectGuard;
import de.splatgames.parison.module.api.document.write.RowVisibility;
import de.splatgames.parison.module.api.document.write.WriteDelegate;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.DocumentChange;
import de.splatgames.parison.server.content.document.guard.DocumentChanges;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.guard.TrashSight;
import de.splatgames.parison.server.content.document.guard.WriteRefused;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Applies the write rules a document type declares to the reads and writes of its whole documents: the rows a reader
 * does not see, the guard that refuses a change, and the documents whose rights govern some places.
 *
 * <p>The order of a write is fixed, because each step relies on the one before: first every row the writer does not
 * see is put back as it is stored, so no write can remove, change or move one; then a last check that no change
 * touches such a row, so a faulty module loses nothing either; then the guard judges the content that will really be
 * stored; last, the changes are split into those the rights of another document allow and those the writer's own
 * access to this document must allow.
 *
 * <p>One instance serves one read or write: it remembers what it learned of the owner documents, so a table of a
 * thousand rows of one character asks for that character once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentWriteRules {

    /**
     * The documents of the project.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Judges the actor's access.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Judges the actor's access to what is left of documents that are no longer in the project.
     */
    @NotNull
    private final TrashSight trash;

    /**
     * The project.
     */
    @NotNull
    private final UUID projectId;

    /**
     * The actor's access.
     */
    @NotNull
    private final EffectiveAccess access;

    /**
     * What the actor may read, by owner document id.
     */
    @NotNull
    private final Map<String, Boolean> reads = new HashMap<>();

    /**
     * What the actor may change, by owner document id.
     */
    @NotNull
    private final Map<String, Boolean> changes = new HashMap<>();

    /**
     * Creates the rules of one read or write.
     *
     * @param documents the documents of the project
     * @param guard     judges the actor's access
     * @param trash     judges the actor's access to what is left of documents that are no longer in the project
     * @param projectId the project
     * @param access    the actor's access
     */
    DocumentWriteRules(@NotNull final DocumentRepository documents,
                       @NotNull final DocumentGuard guard,
                       @NotNull final TrashSight trash,
                       @NotNull final UUID projectId,
                       @NotNull final EffectiveAccess access) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.trash = Objects.requireNonNull(trash, "trash");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.access = Objects.requireNonNull(access, "access");
    }

    /**
     * Tells whether a type declares any write rule, so its content must be decoded for a read or write.
     *
     * @param definition the type
     * @return {@code true} if the type declares a guard, a write delegate or a row visibility
     */
    static boolean declared(@NotNull final DocumentDefinition<?> definition) {
        return definition.guard().isPresent() || definition.writeDelegate().isPresent()
                || definition.rowVisibility().isPresent();
    }

    /**
     * Tells whether a type lets the rights of other documents govern some of its places.
     *
     * @param definition the type
     * @return {@code true} if the type declares a write delegate
     */
    static boolean delegates(@NotNull final DocumentDefinition<?> definition) {
        return definition.writeDelegate().isPresent();
    }

    /**
     * Returns the content a reader sees.
     *
     * @param definition the type
     * @param content    the stored content in the current data version
     * @return the content without the rows the reader does not see; {@code content} itself if it hides none
     */
    @NotNull
    JsonNode shown(@NotNull final DocumentDefinition<?> definition, @NotNull final JsonNode content) {
        return this.shownTyped(definition, content);
    }

    /**
     * Returns which places of a content belong to rows the reader does not see.
     *
     * @param definition the type
     * @param content    the stored content in the current data version
     * @param recorded   tells the value the document's history last recorded at a place, for rows that are gone
     * @return whether a place is governed by a document the reader may not read
     */
    @NotNull
    Predicate<DocumentPath> hiddenPlaces(@NotNull final DocumentDefinition<?> definition,
                                         @NotNull final JsonNode content,
                                         @NotNull final Function<DocumentPath, Optional<JsonNode>> recorded) {
        return this.hiddenTyped(definition, content, recorded);
    }

    /**
     * Returns which places of a content belong to rows the reader does not see, typed.
     *
     * @param <T>        the content type
     * @param definition the type
     * @param content    the stored content in the current data version
     * @param recorded   tells the value the document's history last recorded at a place, for rows that are gone
     * @return whether a place is governed by a document the reader may not read
     */
    @NotNull
    private <T> Predicate<DocumentPath> hiddenTyped(@NotNull final DocumentDefinition<T> definition,
                                                    @NotNull final JsonNode content,
                                                    @NotNull final Function<DocumentPath, Optional<JsonNode>>
                                                            recorded) {
        final Optional<RowVisibility<T>> visibility = definition.rowVisibility();
        if (visibility.isEmpty()) {
            return place -> false;
        }
        final T value = decode(definition, content);
        final boolean seesAll = visibility.get().shown(value, this::mayRead).equals(value);
        return place -> {
            final Optional<DocumentRef> owner = visibility.get().governedBy(value, place);
            if (owner.isPresent()) {
                return !this.mayRead(owner.get());
            }
            // A row that is gone is as hidden as the document that governed it, as the history recorded it.
            final Optional<DocumentPath> gone = goneRow(content, place);
            if (gone.isPresent()) {
                final Optional<RowVisibility.Former> former = visibility.get().formerGovernor(gone.get(), recorded);
                if (former.isPresent()) {
                    return former.get().governor().filter(governor -> !this.mayRead(governor)).isPresent();
                }
            }
            // A place no row governs may still hold hidden rows: a container above them, or a row that is gone and
            // whose owner is no longer known. A reader who does not see every row sees only places of rows that
            // still exist and single values outside rows.
            return !seesAll && !openPlace(content, place);
        };
    }

    /**
     * Returns the row a place lies in if the row is no longer in the content.
     *
     * @param content the stored content
     * @param place   the place
     * @return the place of the row; empty if the place lies in a row that exists or in none
     */
    @NotNull
    private static Optional<DocumentPath> goneRow(@NotNull final JsonNode content, @NotNull final DocumentPath place) {
        JsonNode node = content;
        DocumentPath at = DocumentPath.ROOT;
        for (final DocumentPath.Segment segment : place.segments()) {
            if (!segment.element()) {
                node = node.path(segment.name());
                at = at.property(segment.name());
                continue;
            }
            at = at.element(segment.name());
            JsonNode found = null;
            for (final JsonNode element : node) {
                if (element.isObject() && element.path("id").isString()
                        && element.path("id").stringValue().equals(segment.name())) {
                    found = element;
                    break;
                }
            }
            if (found == null) {
                return Optional.of(at);
            }
            node = found;
        }
        return Optional.empty();
    }

    /**
     * Tells whether a place no row governs is open to every reader: it lies inside an element that still exists, or it
     * holds a single value outside every element.
     *
     * @param content the stored content
     * @param place   the place
     * @return {@code true} if the place holds nothing of a row it does not belong to
     */
    private static boolean openPlace(@NotNull final JsonNode content, @NotNull final DocumentPath place) {
        JsonNode node = content;
        boolean inElement = false;
        for (final DocumentPath.Segment segment : place.segments()) {
            if (segment.element()) {
                JsonNode found = null;
                for (final JsonNode element : node) {
                    if (element.isObject() && element.path("id").isString()
                            && element.path("id").stringValue().equals(segment.name())) {
                        found = element;
                        break;
                    }
                }
                if (found == null) {
                    return false;
                }
                node = found;
                inElement = true;
            } else {
                node = node.path(segment.name());
            }
        }
        return inElement || node.isValueNode();
    }

    /**
     * Applies the rules to a write of a whole document.
     *
     * @param definition the type
     * @param document   the written document
     * @param stored     the stored content in the current data version
     * @param written    the content the writer sent, canonical
     * @param source     who made the change
     * @param project    the project's documents as the writer may read them, for the type's guard
     * @param denied     for a delegated write, the refusal the writer's own access to the document gave, answered
     *                   when none of the changes lies in a place a document they may change governs; {@code null}
     *                   when the writer may change the document itself
     * @return the content to store and the changes the writer's access to the document must allow
     * @throws ApiException with status 409 {@link ProblemType#EDIT_REFUSED} if the guard refuses, or the write takes
     *                      the key of a row the writer does not see; {@code denied} if the write is delegated and
     *                      changes no governed place at all
     * @throws WriteRefused if the write is delegated and changes a place no document the writer may change governs
     */
    @NotNull
    Outcome write(@NotNull final DocumentDefinition<?> definition,
                  @NotNull final DocumentRef document,
                  @NotNull final JsonNode stored,
                  @NotNull final JsonNode written,
                  @NotNull final EditSource source,
                  @NotNull final ProjectDocuments project,
                  @Nullable final ApiException denied) {
        return this.writeTyped(definition, document, stored, written, source, project, denied);
    }

    /**
     * Asks a type's guard about a change the server makes itself, with the whole content on both sides.
     *
     * @param definition the type
     * @param document   the changed document
     * @param stored     the stored content in the current data version
     * @param written    the content to store
     * @param project    the project's documents, all of them, since the server makes the change
     * @return the guard's sentence, or {@code null} if the type has no guard or it allows the change
     */
    @Nullable
    static String serverRefusal(@NotNull final DocumentDefinition<?> definition,
                                @NotNull final DocumentRef document,
                                @NotNull final JsonNode stored,
                                @NotNull final JsonNode written,
                                @NotNull final ProjectDocuments project) {
        return refusalTyped(definition, document, stored, written, project);
    }

    /**
     * Asks a type's guard about a new document, as a change from the type's initial content that the guard knows for
     * a creation: that content was never stored, so nothing held in it is lost.
     *
     * @param definition the type
     * @param document   the new document
     * @param written    the content it is created with, canonical
     * @param source     who makes the creation
     * @param project    the project's documents as the creator may read them
     * @return the guard's sentence, or {@code null} if the type has no guard or it allows the content
     */
    @Nullable
    static String creationRefusal(@NotNull final DocumentDefinition<?> definition,
                                  @NotNull final DocumentRef document,
                                  @NotNull final JsonNode written,
                                  @NotNull final EditSource source,
                                  @NotNull final ProjectDocuments project) {
        return creationTyped(definition, document, written, source, project);
    }

    /**
     * Asks a type's guard about a new document, typed.
     *
     * @param <T>        the content type
     * @param definition the type
     * @param document   the new document
     * @param written    the content it is created with
     * @param source     who makes the creation
     * @param project    the project's documents
     * @return the guard's sentence, or {@code null}
     */
    @Nullable
    private static <T> String creationTyped(@NotNull final DocumentDefinition<T> definition,
                                            @NotNull final DocumentRef document,
                                            @NotNull final JsonNode written,
                                            @NotNull final EditSource source,
                                            @NotNull final ProjectDocuments project) {
        final Optional<ProjectGuard<T>> editGuard = definition.guard();
        if (editGuard.isEmpty()) {
            return null;
        }
        return editGuard.get().refusal(new GuardedEdit<>(document, definition.newContent(), decode(definition,
                written), source, GuardDocuments.askedBy(project, definition.type().module()), true));
    }

    /**
     * Returns the content a reader sees, typed.
     *
     * @param <T>        the content type
     * @param definition the type
     * @param content    the stored content
     * @return the content the reader sees
     */
    @NotNull
    private <T> JsonNode shownTyped(@NotNull final DocumentDefinition<T> definition, @NotNull final JsonNode content) {
        final Optional<RowVisibility<T>> visibility = definition.rowVisibility();
        if (visibility.isEmpty()) {
            return content;
        }
        final T value = decode(definition, content);
        final T shown = visibility.get().shown(value, this::mayRead);
        return shown.equals(value) ? content : encode(definition, shown);
    }

    /**
     * Applies the rules to a write, typed.
     *
     * @param <T>        the content type
     * @param definition the type
     * @param document   the written document
     * @param stored     the stored content
     * @param sent       the written content
     * @param source     who made the change
     * @param project    the project's documents as the writer may read them
     * @param denied     for a delegated write, the writer's own refusal; {@code null} when not delegated
     * @return the outcome
     */
    @NotNull
    private <T> Outcome writeTyped(@NotNull final DocumentDefinition<T> definition,
                                   @NotNull final DocumentRef document,
                                   @NotNull final JsonNode stored,
                                   @NotNull final JsonNode sent,
                                   @NotNull final EditSource source,
                                   @NotNull final ProjectDocuments project,
                                   @Nullable final ApiException denied) {
        if (!declared(definition)) {
            return new Outcome(sent, DocumentChanges.whole(stored, sent));
        }
        final T before = decode(definition, stored);
        T after = decode(definition, sent);
        JsonNode content = sent;
        final Optional<RowVisibility<T>> visibility = definition.rowVisibility();
        if (visibility.isPresent()) {
            final T kept;
            try {
                kept = visibility.get().kept(before, after, this::mayRead);
            } catch (final IllegalArgumentException refused) {
                throw ApiException.conflict(ProblemType.EDIT_REFUSED, Objects.requireNonNullElse(refused.getMessage(),
                        "The write takes the place of something you do not see. Nothing was changed."));
            }
            if (!kept.equals(after)) {
                after = kept;
                content = encode(definition, kept);
            }
            // The rows put back must be exactly as stored; a fault of the module must not lose or show one.
            for (final DocumentChange change : DocumentChanges.whole(stored, content)) {
                if (change instanceof final DocumentChange.Leaf leaf
                        && (hidden(visibility.get().governedBy(before, leaf.path()))
                        || hidden(visibility.get().governedBy(after, leaf.path())))) {
                    throw ApiException.conflict(ProblemType.EDIT_REFUSED, "The write would change something you "
                            + "do not see. Nothing was changed.");
                }
            }
        }
        final Optional<ProjectGuard<T>> editGuard = definition.guard();
        if (editGuard.isPresent()) {
            final String refusal = editGuard.get().refusal(new GuardedEdit<>(document, before, after, source,
                    GuardDocuments.askedBy(project, definition.type().module())));
            if (refusal != null) {
                throw ApiException.conflict(ProblemType.EDIT_REFUSED, refusal);
            }
        }
        final List<DocumentChange> all = DocumentChanges.whole(stored, content);
        final Optional<WriteDelegate<T>> delegate = definition.writeDelegate();
        if (delegate.isEmpty() || this.access.agent() != null) {
            return new Outcome(content, all);
        }
        final T written = after;
        // A paste changes hundreds of values of one owner, whose rights are the same for all of them.
        final Map<DocumentRef, Boolean> changeable = new HashMap<>();
        final Predicate<DocumentRef> mine = owner -> changeable.computeIfAbsent(owner, this::mayChange);
        final AddedElements added = AddedElements.of(stored, all, element -> delegate.get().addedBy(written, element)
                .filter(mine).isPresent());
        if (denied != null && (all.isEmpty() || !ContentShape.kept(stored, added.without(content)))) {
            // A writer without access of their own changes values and adds the elements the delegate grants, never
            // the order of rows or an empty container, which no value governs; and a save that changes nothing is not
            // theirs to store.
            throw denied;
        }
        final List<DocumentChange> own = new ArrayList<>();
        final List<DocumentChange> refused = new ArrayList<>();
        boolean governed = false;
        for (final DocumentChange change : all) {
            if (added.holds(change)) {
                governed = true;
                continue;
            }
            final Optional<DocumentRef> owner = change instanceof final DocumentChange.Leaf leaf
                    ? delegate.get().governedBy(after, leaf.path()).or(() -> delegate.get().governedBy(before,
                    leaf.path()))
                    : Optional.empty();
            if (owner.isPresent() && mine.test(owner.get())) {
                governed = true;
                continue;
            }
            if (denied != null) {
                refused.add(change);
            } else {
                own.add(change);
            }
        }
        if (denied != null && !refused.isEmpty() && !governed) {
            throw denied;
        }
        if (!refused.isEmpty()) {
            throw new WriteRefused(refused.size() == 1 ? "You may not change this value here; it is kept for you to "
                    + "copy or discard" : "You may not change " + refused.size() + " of these values here; they are "
                    + "kept for you to copy or discard", refused);
        }
        return new Outcome(content, own);
    }

    /**
     * Asks a type's guard, typed.
     *
     * @param <T>        the content type
     * @param definition the type
     * @param document   the changed document
     * @param stored     the stored content
     * @param written    the content to store
     * @param project    the project's documents
     * @return the guard's sentence, or {@code null}
     */
    @Nullable
    private static <T> String refusalTyped(@NotNull final DocumentDefinition<T> definition,
                                           @NotNull final DocumentRef document,
                                           @NotNull final JsonNode stored,
                                           @NotNull final JsonNode written,
                                           @NotNull final ProjectDocuments project) {
        final Optional<ProjectGuard<T>> editGuard = definition.guard();
        if (editGuard.isEmpty()) {
            return null;
        }
        return editGuard.get().refusal(new GuardedEdit<>(document, decode(definition, stored),
                decode(definition, written), EditSource.direct(), GuardDocuments.askedBy(project,
                definition.type().module())));
    }

    /**
     * Tells whether an owner hides its place from the actor.
     *
     * @param owner the owner of a place, or empty
     * @return {@code true} if the place has an owner the actor may not read
     */
    private boolean hidden(@NotNull final Optional<DocumentRef> owner) {
        return owner.isPresent() && !this.mayRead(owner.get());
    }

    /**
     * Tells whether the actor may read a document that owns rows.
     *
     * <p>An owner in the trash is read by whoever read it before. One that is gone for good has no rights left its
     * rows could follow, so they are shown only to the people who administer the project.
     *
     * @param owner the owner
     * @return {@code true} if the actor may read it, or might read it before it went to the trash
     */
    private boolean mayRead(@NotNull final DocumentRef owner) {
        return this.reads.computeIfAbsent(owner.id(), id -> {
            final Optional<DocumentEntity> document = this.find(id);
            if (document.isEmpty()) {
                final UUID missing = ReferenceStore.uuidOrNull(id);
                return missing == null ? this.access.folders().exempt()
                        : this.trash.reads(this.access, this.projectId, missing);
            }
            final DocumentEntity found = document.get();
            return this.access.folders().seesDocument(found.folderId(), found.id())
                    && this.guard.allows(this.access, DocumentGuard.place(found), Action.READ);
        });
    }

    /**
     * Tells whether the actor may change a document whose rights govern some places.
     *
     * @param owner the owner
     * @return {@code true} if the actor may change it; {@code false} if it does not exist
     */
    private boolean mayChange(@NotNull final DocumentRef owner) {
        return this.changes.computeIfAbsent(owner.id(), id -> {
            final Optional<DocumentEntity> document = this.find(id);
            if (document.isEmpty()) {
                return Boolean.FALSE;
            }
            final DocumentEntity found = document.get();
            return this.access.folders().seesDocument(found.folderId(), found.id())
                    && this.access.folders().changes(found.folderId())
                    && this.guard.allows(this.access, DocumentGuard.place(found), Action.CHANGE);
        });
    }

    /**
     * Finds a document of the project by the id a reference holds.
     *
     * @param id the id
     * @return the document, or empty if the id names none
     */
    @NotNull
    private Optional<DocumentEntity> find(@NotNull final String id) {
        final UUID uuid;
        try {
            uuid = UUID.fromString(id);
        } catch (final IllegalArgumentException notAnId) {
            return Optional.empty();
        }
        return this.documents.findByIdAndProjectId(uuid, this.projectId);
    }

    /**
     * Decodes content.
     *
     * @param <T>        the content type
     * @param definition the type
     * @param content    the content
     * @return the value
     * @throws ApiException with status 422 if the content does not decode
     */
    @NotNull
    private static <T> T decode(@NotNull final DocumentDefinition<T> definition, @NotNull final JsonNode content) {
        return definition.codec().parse(JsonNodeOps.INSTANCE, content).getOrThrow(message -> ApiException.invalid(
                "The content is not a valid " + definition.type().id() + ": " + message));
    }

    /**
     * Encodes a value.
     *
     * @param <T>        the content type
     * @param definition the type
     * @param value      the value
     * @return the content
     * @throws IllegalStateException if the module cannot encode its own value
     */
    @NotNull
    private static <T> JsonNode encode(@NotNull final DocumentDefinition<T> definition, @NotNull final T value) {
        return definition.codec().encodeStart(JsonNodeOps.INSTANCE, value).getOrThrow(IllegalStateException::new);
    }

    /**
     * What a write stores, and what of it the writer's own access to the document must allow.
     *
     * @param content the content to store
     * @param scoped  the changes the writer's access to the document must allow; the changes another document's
     *                rights allowed are left out
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Outcome(@NotNull JsonNode content, @NotNull @Unmodifiable List<DocumentChange> scoped) {

        /**
         * Copies the changes.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Outcome {
            Objects.requireNonNull(content, "content");
            scoped = List.copyOf(scoped);
        }
    }
}
