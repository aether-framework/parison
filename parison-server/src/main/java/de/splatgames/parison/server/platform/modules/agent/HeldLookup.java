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


package de.splatgames.parison.server.platform.modules.agent;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.server.content.document.guard.TrashSight;
import de.splatgames.parison.server.content.document.service.DocumentRewriter;
import de.splatgames.parison.server.content.folder.persistence.FolderTrash;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.platform.modules.loading.ProjectServices;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Tells an action whether a document its caller cannot read, or one in the trash, already holds what it is about to
 * make; what {@code ActionCall.elsewhere(...)} answers. Through {@link #bind(EffectiveAccess, UUID)} it answers
 * {@code ServiceCall.elsewhere(...)}, which asks only the documents stored now.
 *
 * <p>The component is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class HeldLookup {

    /**
     * Logs documents that cannot be read.
     */
    private static final Logger LOG = LoggerFactory.getLogger(HeldLookup.class);

    /**
     * The definitions of the active modules.
     */
    @NotNull
    private final ActiveDefinitions definitions;

    /**
     * Reads the documents of the project and of the trash.
     */
    @NotNull
    private final FolderTrash trash;

    /**
     * Judges whether the caller may read a document, or could before it was deleted.
     */
    @NotNull
    private final TrashSight sight;

    /**
     * Brings stored content to the current data version.
     */
    @NotNull
    private final DocumentRewriter rewriter;

    /**
     * Tells the time, which decides what can still be restored.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the component.
     *
     * @param definitions the definitions of the active modules
     * @param trash       reads the documents of the project and of the trash
     * @param sight       judges whether the caller may read a document, or could before it was deleted
     * @param rewriter    brings stored content to the current data version
     * @param clock       tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    HeldLookup(@NotNull final ActiveDefinitions definitions,
               @NotNull final FolderTrash trash,
               @NotNull final TrashSight sight,
               @NotNull final DocumentRewriter rewriter,
               @NotNull final Clock clock) {
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.trash = Objects.requireNonNull(trash, "trash");
        this.sight = Objects.requireNonNull(sight, "sight");
        this.rewriter = Objects.requireNonNull(rewriter, "rewriter");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Looks through every document of a type.
     *
     * @param <T>       the content type
     * @param access    the caller's access
     * @param projectId the project
     * @param module    the module whose action asks
     * @param type      the type, one of that module
     * @param holds     tells whether a content holds what the action asks for
     * @return where it is held
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the type is none of the module's or is stored in parts
     */
    @NotNull
    <T> HeldElsewhere find(@NotNull final EffectiveAccess access,
                           @NotNull final UUID projectId,
                           @NotNull final ModuleId module,
                           @NotNull final DocumentType<T> type,
                           @NotNull final Predicate<? super T> holds) {
        Objects.requireNonNull(holds, "holds");
        final DocumentDefinition<T> definition = this.definition(module, type);
        HeldElsewhere answer = HeldElsewhere.NOWHERE;
        for (final FolderTrash.Kept document : this.trash.documentsOf(projectId, module.toString(), type.name(),
                this.clock.instant().minus(FolderService.UNDO_WINDOW))) {
            if (!this.holds(definition, document, holds)) {
                continue;
            }
            if (!this.sight.reads(access, projectId, document)) {
                return HeldElsewhere.HIDDEN;
            }
            if (!document.trashed()) {
                answer = HeldElsewhere.SEEN;
            } else if (answer == HeldElsewhere.NOWHERE) {
                answer = HeldElsewhere.TRASHED;
            }
        }
        return answer;
    }

    /**
     * Binds the lookup to one person's access to one project, for the services that person's calls find.
     *
     * <p>The bound lookup asks only the documents stored now: a service gives nothing of the trash, so what lies there
     * cannot be left out of what it gives. It reads and decodes the documents of a type once, at its first question,
     * and answers every later question of the same use from them, so it belongs to one use, such as one export or one
     * module call; it is thread-safe.
     *
     * @param access    the person's access
     * @param projectId the project
     * @return the lookup, asking for the module whose service asks
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public ProjectServices.Elsewhere bind(@NotNull final EffectiveAccess access, @NotNull final UUID projectId) {
        return new Bound(this, Objects.requireNonNull(access, "access"), Objects.requireNonNull(projectId,
                "projectId"), new ConcurrentHashMap<>());
    }

    /**
     * Reads and decodes every document of a type that is stored now, for a bound lookup.
     *
     * @param <T>       the content type
     * @param access    the person's access
     * @param projectId the project
     * @param module    the module whose service asks
     * @param type      the type, one of that module
     * @return the documents with their content; a document whose content cannot be read is left out
     * @throws IllegalArgumentException if the type is none of the module's or is stored in parts
     */
    @NotNull
    private <T> List<Stored> stored(@NotNull final EffectiveAccess access,
                                    @NotNull final UUID projectId,
                                    @NotNull final ModuleId module,
                                    @NotNull final DocumentType<T> type) {
        final DocumentDefinition<T> definition = this.definition(module, type);
        final List<Stored> stored = new ArrayList<>();
        for (final FolderTrash.Kept document : this.trash.documentsOf(projectId, module.toString(), type.name(),
                this.clock.instant())) {
            if (document.trashed()) {
                continue;
            }
            final T content = this.content(definition, document);
            if (content != null) {
                stored.add(new Stored(content, () -> this.sight.reads(access, projectId, document)));
            }
        }
        return List.copyOf(stored);
    }

    /**
     * Finds the definition of a type an action may ask about.
     *
     * @param <T>    the content type
     * @param module the module whose action asks
     * @param type   the type
     * @return the definition
     * @throws IllegalArgumentException if the type is none of the module's or is stored in parts
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private <T> DocumentDefinition<T> definition(@NotNull final ModuleId module, @NotNull final DocumentType<T> type) {
        return (DocumentDefinition<T>) this.definitions.find(module.toString()).stream()
                .flatMap(found -> found.documents().stream())
                .filter(document -> document.type().equals(type) && !document.storedInParts())
                .findFirst().orElseThrow(() -> new IllegalArgumentException(type + " is no document type of "
                        + module + " that is stored whole"));
    }

    /**
     * Tells whether one document holds what the action asks for.
     *
     * @param <T>        the content type
     * @param definition the type's definition
     * @param document   the document with its stored content
     * @param holds      the question
     * @return the answer; {@code false} for content that cannot be read
     */
    private <T> boolean holds(@NotNull final DocumentDefinition<T> definition,
                              @NotNull final FolderTrash.Kept document,
                              @NotNull final Predicate<? super T> holds) {
        final T content = this.content(definition, document);
        return content != null && holds.test(content);
    }

    /**
     * Decodes one document's stored content in the current data version.
     *
     * @param <T>        the content type
     * @param definition the type's definition
     * @param document   the document with its stored content
     * @return the content, or {@code null} if it cannot be read
     */
    @Nullable
    private <T> T content(@NotNull final DocumentDefinition<T> definition, @NotNull final FolderTrash.Kept document) {
        try {
            return this.rewriter.decode(definition, this.rewriter.current(definition,
                    Objects.requireNonNull(document.content(), "content"), document.dataVersion()));
        } catch (final RuntimeException unreadable) {
            LOG.warn("Document {} cannot be read, so it is passed over in a lookup", document.id(), unreadable);
            return null;
        }
    }

    /**
     * A document stored now, decoded once for a bound lookup.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Stored {

        /**
         * The decoded content.
         */
        @NotNull
        private final Object content;

        /**
         * Judges whether the person may read the document, asked at most once.
         */
        @NotNull
        private final BooleanSupplier judge;

        /**
         * Whether the person may read the document, once judged; {@code null} before. A race judges twice and agrees.
         */
        @Nullable
        private volatile Boolean readable;

        /**
         * Creates the entry.
         *
         * @param content the decoded content
         * @param judge   judges whether the person may read the document
         */
        private Stored(@NotNull final Object content, @NotNull final BooleanSupplier judge) {
            this.content = content;
            this.judge = judge;
        }

        /**
         * Tells whether the person may read the document, judging it at the first question.
         *
         * @return {@code true} if the person may read it
         */
        private boolean readable() {
            Boolean known = this.readable;
            if (known == null) {
                known = this.judge.getAsBoolean();
                this.readable = known;
            }
            return known;
        }
    }

    /**
     * The lookup of one person in one project.
     *
     * @param held      looks through the documents
     * @param access    the person's access
     * @param projectId the project
     * @param documents the documents stored now, read once per module and type at its first question
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Bound(@NotNull HeldLookup held,
                         @NotNull EffectiveAccess access,
                         @NotNull UUID projectId,
                         @NotNull Map<DocumentType<?>, List<Stored>> documents) implements ProjectServices.Elsewhere {

        /**
         * Looks through every document of a type of the asking module that is stored now.
         *
         * @param <T>   the content type
         * @param owner the module whose service asks
         * @param type  the type
         * @param holds the question
         * @return where it is held: {@link HeldElsewhere#HIDDEN}, {@link HeldElsewhere#SEEN} or
         *         {@link HeldElsewhere#NOWHERE}
         * @throws IllegalArgumentException if the type is none of the module's or is stored in parts
         */
        @NotNull
        @Override
        @SuppressWarnings("unchecked")
        public <T> HeldElsewhere find(@NotNull final ModuleId owner,
                                      @NotNull final DocumentType<T> type,
                                      @NotNull final Predicate<? super T> holds) {
            Objects.requireNonNull(holds, "holds");
            if (!type.module().equals(owner)) {
                throw new IllegalArgumentException(type + " is no document type of " + owner);
            }
            HeldElsewhere answer = HeldElsewhere.NOWHERE;
            for (final Stored document : this.documents.computeIfAbsent(type, key -> this.held.stored(this.access,
                    this.projectId, owner, type))) {
                if (!holds.test((T) document.content)) {
                    continue;
                }
                if (!document.readable()) {
                    return HeldElsewhere.HIDDEN;
                }
                answer = HeldElsewhere.SEEN;
            }
            return answer;
        }
    }
}
