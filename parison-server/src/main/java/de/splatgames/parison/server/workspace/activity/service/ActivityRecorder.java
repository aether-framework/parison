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

package de.splatgames.parison.server.workspace.activity.service;

import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.activity.persistence.DocumentChangeEntity;
import de.splatgames.parison.server.workspace.activity.persistence.DocumentChangeRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Records what users do with documents: the change history and what each user last worked on.
 *
 * <h2>Changes</h2>
 * {@link #changed(DocumentEntity, ChangeKind, UserEntity, Instant)} writes a {@link DocumentChangeEntity} in the
 * caller's transaction, so a change and its record commit or roll back together.
 *
 * <p>Editors save automatically every few seconds, so one sitting would otherwise fill the history with saves. An
 * {@link ChangeKind#UPDATED} change therefore continues the document's latest change instead of adding a row when
 * that change is also an {@code UPDATED} change by the same author, at most {@link #COALESCE_WINDOW} earlier: the row
 * keeps its id and moves to the new time. The window is measured from the latest save, so a sitting with a save at
 * least every five minutes stays one row however long it lasts. Any other change in between, by anyone and of any
 * kind, starts a new row; daily activity therefore counts sittings rather than saves. The author is the user
 * together with the agent acting for them and its tool call, if any: a user's saves and their agent's saves are
 * separate rows, and every row names the agent next to the user.
 *
 * <h2>Recent documents</h2>
 * A change also moves the document to the top of the user's recent documents, except an
 * {@linkplain ChangeKind#IMPORTED import}, which creates many documents nobody has worked on yet.
 * {@link #opened(UserEntity, UUID)} does the same when a person opens a document in the browser. These touches run
 * after the caller's transaction commits, in a transaction of their own, and a failed touch is logged and dropped:
 * what a user last looked at is never worth failing a request for.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActivityService
 */
@Component
public class ActivityRecorder {

    /**
     * How long after a user's save of a document another save of theirs still continues the same change row.
     */
    public static final Duration COALESCE_WINDOW = Duration.ofMinutes(5);

    /**
     * Logs touches that could not be written.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ActivityRecorder.class);

    /**
     * Stores the change history.
     */
    @NotNull
    private final DocumentChangeRepository changes;

    /**
     * Writes recent-document rows in their own transaction.
     */
    @NotNull
    private final RecentDocumentTouches touches;

    /**
     * The source of ids and of the time a document was opened.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the recorder.
     *
     * @param changes stores the change history
     * @param touches writes recent-document rows
     * @param clock   the source of ids and times
     * @throws NullPointerException if an argument is {@code null}
     */
    public ActivityRecorder(@NotNull final DocumentChangeRepository changes,
                            @NotNull final RecentDocumentTouches touches,
                            @NotNull final Clock clock) {
        this.changes = Objects.requireNonNull(changes, "changes");
        this.touches = Objects.requireNonNull(touches, "touches");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Records a change of a document by a user.
     *
     * @param document the document after the change; for {@link ChangeKind#DELETED} the document as it was
     * @param kind     what happened
     * @param user     the user who made the change, also when acting with an API token
     * @param at       when it happened, the same time the document stores
     * @throws NullPointerException if an argument is {@code null}
     */
    public void changed(@NotNull final DocumentEntity document,
                        @NotNull final ChangeKind kind,
                        @NotNull final UserEntity user,
                        @NotNull final Instant at) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(at, "at");
        if (!this.continued(document, kind, user, at)) {
            this.changes.save(this.row(document, kind, user, at));
        }
        if (kind != ChangeKind.IMPORTED && kind != ChangeKind.DELETED) {
            this.touchAfterCommit(user.id(), document.id(), at);
        }
    }

    /**
     * Records that a user renamed a document.
     *
     * @param document     the document after the rename
     * @param previousName its name before
     * @param user         the user who renamed it
     * @param at           when
     * @throws NullPointerException if an argument is {@code null}
     */
    public void renamed(@NotNull final DocumentEntity document,
                        @NotNull final String previousName,
                        @NotNull final UserEntity user,
                        @NotNull final Instant at) {
        this.changes.save(this.row(document, ChangeKind.RENAMED, user, at).renamedFrom(previousName));
        this.touchAfterCommit(user.id(), document.id(), at);
    }

    /**
     * Records that a user moved a document, and moves the place of its earlier changes with it.
     *
     * <p>Access to a document's recorded changes is judged by where the document is now, so a document moved into a
     * folder some people may not see takes its whole history out of their sight, and one moved out brings it along.
     *
     * @param document the document after the move
     * @param from     the folder it was in, or {@code null} for the top of the project
     * @param user     the user who moved it
     * @param at       when
     * @throws NullPointerException if {@code document}, {@code user} or {@code at} is {@code null}
     */
    public void moved(@NotNull final DocumentEntity document,
                      @Nullable final UUID from,
                      @NotNull final UserEntity user,
                      @NotNull final Instant at) {
        this.changes.relocate(document.id(), document.folderId());
        this.changes.save(this.row(document, ChangeKind.MOVED, user, at).movedBetween(from, document.folderId()));
    }

    /**
     * Records a change of a folder by a user.
     *
     * @param folder       the folder after the change; for {@link ChangeKind#FOLDER_DELETED} as it was
     * @param kind         what happened, one of the {@code FOLDER_} kinds
     * @param previousName the name before a rename, or {@code null}
     * @param from         for a move, the parent before, or {@code null} for the top of the project
     * @param user         the user who changed it
     * @param at           when
     * @throws NullPointerException if {@code folder}, {@code kind}, {@code user} or {@code at} is {@code null}
     */
    public void folderChanged(@NotNull final FolderEntity folder,
                              @NotNull final ChangeKind kind,
                              @Nullable final String previousName,
                              @Nullable final UUID from,
                              @NotNull final UserEntity user,
                              @NotNull final Instant at) {
        final DocumentChangeEntity row = DocumentChangeEntity.ofFolder(UUID.fromString(OrderedIds.next(this.clock)),
                folder.projectId(), folder.id(), folder.name(), user.id(), kind, at);
        if (previousName != null) {
            row.renamedFrom(previousName);
        }
        if (kind == ChangeKind.FOLDER_MOVED) {
            row.movedBetween(from, folder.parentId());
        }
        this.changes.save(row);
    }

    /**
     * Records a change of a file by a user; a move also moves the place of the file's earlier changes with it.
     *
     * @param projectId    the project
     * @param fileId       the file
     * @param name         the file's name after the change; for {@link ChangeKind#FILE_DELETED} as it was
     * @param folderId     the folder the file is in after the change, or {@code null} for the top
     * @param kind         what happened, one of the {@code FILE_} kinds
     * @param previousName the name before a rename, or {@code null}
     * @param from         for a move, the folder before, or {@code null} for the top of the project
     * @param user         the user who changed it
     * @param at           when
     * @throws NullPointerException if {@code projectId}, {@code fileId}, {@code name}, {@code kind}, {@code user} or
     *                              {@code at} is {@code null}
     */
    public void fileChanged(@NotNull final UUID projectId,
                            @NotNull final UUID fileId,
                            @NotNull final String name,
                            @Nullable final UUID folderId,
                            @NotNull final ChangeKind kind,
                            @Nullable final String previousName,
                            @Nullable final UUID from,
                            @NotNull final UserEntity user,
                            @NotNull final Instant at) {
        final DocumentChangeEntity row = DocumentChangeEntity.ofFile(UUID.fromString(OrderedIds.next(this.clock)),
                projectId, fileId, name, folderId, user.id(), kind, at);
        if (previousName != null) {
            row.renamedFrom(previousName);
        }
        if (kind == ChangeKind.FILE_MOVED) {
            this.changes.relocateFile(fileId, folderId);
            row.movedBetween(from, folderId);
        }
        this.changes.save(row);
    }

    /**
     * Moves the place of the changes recorded in deleted folders to the folder they were in.
     *
     * @param folders the deleted folders whose changes stay readable for whoever sees {@code target}
     * @param target  the folder to place them in, or {@code null} for the top of the project
     * @throws NullPointerException if {@code folders} is {@code null}
     */
    public void relocate(@NotNull final Collection<UUID> folders, @Nullable final UUID target) {
        if (!folders.isEmpty()) {
            this.changes.relocateFrom(folders, target);
        }
    }

    /**
     * Creates the row of a document change.
     *
     * @param document the document
     * @param kind     what happened
     * @param user     who did it
     * @param at       when
     * @return the row, placed where the document is
     */
    @NotNull
    private DocumentChangeEntity row(@NotNull final DocumentEntity document,
                                     @NotNull final ChangeKind kind,
                                     @NotNull final UserEntity user,
                                     @NotNull final Instant at) {
        return new DocumentChangeEntity(UUID.fromString(OrderedIds.next(this.clock)), document.projectId(),
                document.id(), document.name(), document.moduleId(), document.typeName(), user.id(), kind, at)
                .at(document.folderId());
    }

    /**
     * Moves the document's latest change to a new time if the change continues it.
     *
     * @param document the document after the change
     * @param kind     what happened
     * @param user     the user who made the change
     * @param at       when it happened
     * @return {@code true} if the latest change was moved and no row must be added
     */
    private boolean continued(@NotNull final DocumentEntity document,
                              @NotNull final ChangeKind kind,
                              @NotNull final UserEntity user,
                              @NotNull final Instant at) {
        if (kind != ChangeKind.UPDATED) {
            return false;
        }
        final Optional<DocumentChangeEntity> latest = this.changes
                .findFirstByDocumentIdOrderByChangedAtDescIdDesc(document.id());
        if (latest.isEmpty()) {
            return false;
        }
        final DocumentChangeEntity previous = latest.get();
        final boolean continues = previous.kind() == ChangeKind.UPDATED && user.id().equals(previous.userId())
                && Attribution.forPerson(user.id()).sameAuthor(previous.attribution())
                && !at.isBefore(previous.changedAt()) && !at.isAfter(previous.changedAt().plus(COALESCE_WINDOW));
        if (continues) {
            previous.continueAt(at);
            this.changes.save(previous);
        }
        return continues;
    }

    /**
     * Records that a person opened a document in the browser.
     *
     * <p>The caller decides what counts as opening: Parison counts fetching the content in a browser session, not
     * with an API token, so tools and CI jobs do not fill a person's recent documents.
     *
     * @param user       the user
     * @param documentId the document
     * @throws NullPointerException if an argument is {@code null}
     */
    public void opened(@NotNull final UserEntity user, @NotNull final UUID documentId) {
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(documentId, "documentId");
        this.touchAfterCommit(user.id(), documentId, this.clock.instant());
    }

    /**
     * Touches a document for a user once the current transaction commits, or at once if there is none.
     *
     * @param userId     the user
     * @param documentId the document
     * @param at         when it happened
     */
    private void touchAfterCommit(@NotNull final UUID userId,
                                  @NotNull final UUID documentId,
                                  @NotNull final Instant at) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TouchAfterCommit(this, userId, documentId,
                    at));
        } else {
            this.touchSafely(userId, documentId, at);
        }
    }

    /**
     * Touches a document for a user and logs instead of throwing if that fails.
     *
     * @param userId     the user
     * @param documentId the document
     * @param at         when it happened
     */
    void touchSafely(@NotNull final UUID userId, @NotNull final UUID documentId, @NotNull final Instant at) {
        try {
            this.touches.touch(userId, documentId, at);
        } catch (final RuntimeException exception) {
            LOG.debug("Could not record that user {} touched document {}", userId, documentId, exception);
        }
    }

    /**
     * Touches a document after the transaction that changed it committed, so the row never refers to a document
     * another transaction cannot see yet.
     *
     * @param recorder   the recorder that writes the row
     * @param userId     the user
     * @param documentId the document
     * @param at         when it happened
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TouchAfterCommit(@NotNull ActivityRecorder recorder,
                                    @NotNull UUID userId,
                                    @NotNull UUID documentId,
                                    @NotNull Instant at) implements TransactionSynchronization {

        /**
         * Writes the row.
         */
        @Override
        public void afterCommit() {
            this.recorder.touchSafely(this.userId, this.documentId, this.at);
        }
    }
}
