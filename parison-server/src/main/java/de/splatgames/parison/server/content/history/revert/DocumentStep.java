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

package de.splatgames.parison.server.content.history.revert;

import de.splatgames.parison.server.content.document.patch.ChangedBy;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One thing an agent did to a document as a whole (created, deleted, renamed or moved it) and what an undo does with
 * it.
 *
 * <p>An undo takes such a step back only while nobody built on it: a created document goes to the trash while nobody
 * else changed, renamed, moved or commented it since; a deleted one comes back from the trash while the trash still
 * holds it; a name or a folder goes back while nobody renamed or moved the document since and the old name is free
 * and the old folder still there. Otherwise the step stays, with the reason and, where someone built on it, who.
 *
 * @param kind     what the agent did
 * @param undone   {@code true} if the undo takes it back, {@code false} if it stays
 * @param name     for {@link Kind#RENAMED}, the name the document gets back, else {@code null}
 * @param folder   for {@link Kind#MOVED}, the folder it goes back to as its path of names joined by {@code /}, the
 *                 empty text for the top of the project, else {@code null}
 * @param reason   why it stays; {@code null} when it is undone
 * @param by       who changed the document since, for the reasons that name someone, else {@code null}
 * @param folderId for an undone {@link Kind#MOVED}, the id of the folder it goes back to; {@code null} for the top
 *                 of the project and for every other step. It lets a caller check its rights in the target folder
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentRevert
 */
public record DocumentStep(@NotNull Kind kind,
                           boolean undone,
                           @Nullable String name,
                           @Nullable String folder,
                           @Nullable Reason reason,
                           @Nullable ChangedBy by,
                           @Nullable UUID folderId) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code kind} is {@code null}
     * @throws IllegalArgumentException if an undone step carries a reason, or a step that stays none
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentStep {
        Objects.requireNonNull(kind, "kind");
        if (undone == (reason != null)) {
            throw new IllegalArgumentException("A step that stays carries its reason, an undone one none");
        }
    }

    /**
     * Returns a step the undo takes back.
     *
     * @param kind   what the agent did
     * @param name   the name the document gets back, or {@code null}
     * @param folder the folder it goes back to, or {@code null}
     * @return the step
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    public static DocumentStep undone(@NotNull final Kind kind,
                                      @Nullable final String name,
                                      @Nullable final String folder) {
        return new DocumentStep(kind, true, name, folder, null, null, null);
    }

    /**
     * Returns an undone step that puts a document back into a folder.
     *
     * @param folder   the folder it goes back to as its path of names joined by {@code /}, the empty text for the top
     *                 of the project
     * @param folderId the folder's id, or {@code null} for the top of the project
     * @return the step, of the kind {@link Kind#MOVED}
     * @throws NullPointerException if {@code folder} is {@code null}
     */
    @NotNull
    public static DocumentStep movedBack(@NotNull final String folder, @Nullable final UUID folderId) {
        return new DocumentStep(Kind.MOVED, true, null, Objects.requireNonNull(folder, "folder"), null, null,
                folderId);
    }

    /**
     * Returns a step the undo leaves.
     *
     * @param kind   what the agent did
     * @param reason why it stays
     * @param by     who changed the document since, or {@code null}
     * @return the step
     * @throws NullPointerException if {@code kind} or {@code reason} is {@code null}
     */
    @NotNull
    public static DocumentStep stays(@NotNull final Kind kind,
                                     @NotNull final Reason reason,
                                     @Nullable final ChangedBy by) {
        return new DocumentStep(kind, false, null, null, Objects.requireNonNull(reason, "reason"), by, null);
    }

    /**
     * What an agent did to a document as a whole.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * It created the document; the undo moves it to the trash.
         */
        CREATED,

        /**
         * It moved the document to the trash; the undo brings it back, and with it undoes what the agent changed in
         * it before, where nobody changed it since.
         */
        DELETED,

        /**
         * It renamed the document; the undo gives back the name it had before.
         */
        RENAMED,

        /**
         * It moved the document to another folder; the undo moves it back.
         */
        MOVED
    }

    /**
     * Why an undo leaves a step.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Reason {

        /**
         * Someone else changed, renamed, moved or commented the created document since.
         */
        CHANGED_SINCE,

        /**
         * Someone else renamed the document since.
         */
        RENAMED_SINCE,

        /**
         * Someone else moved the document since.
         */
        MOVED_SINCE,

        /**
         * The trash no longer holds the deleted document: it keeps a deletion for a day.
         */
        TRASH_EMPTIED,

        /**
         * Another entry of the folder has the old name now.
         */
        NAME_TAKEN,

        /**
         * The old folder is gone.
         */
        FOLDER_GONE,

        /**
         * The person who undoes may not make the change there.
         */
        NOT_ALLOWED,

        /**
         * The server or the document's module refused a change the undo planned in the document, so nothing in it is
         * undone.
         */
        REFUSED
    }
}
