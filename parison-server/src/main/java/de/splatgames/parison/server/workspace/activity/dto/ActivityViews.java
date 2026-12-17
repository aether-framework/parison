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

package de.splatgames.parison.server.workspace.activity.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import de.splatgames.parison.server.common.actor.dto.AgentView;
import de.splatgames.parison.server.content.document.dto.DocumentViews;
import de.splatgames.parison.server.content.history.dto.HistoryViews;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.workspace.activity.service.ChangeKind;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The JSON bodies of the activity API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.workspace.activity.web.v1.ActivityController
 */
public final class ActivityViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private ActivityViews() {
    }

    /**
     * A short reference to a project.
     *
     * @param id   the project id
     * @param name the name users see
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectReference", description = "A project, by id and current name.")
    public record ProjectReference(
            @Schema(description = "The project id.") @NotNull UUID id,
            @Schema(description = "The current name of the project.", example = "Starely") @NotNull String name) {
    }

    /**
     * A short reference to a document that may have been deleted.
     *
     * @param id      the document id
     * @param name    the current name, or the name it had when it was deleted
     * @param deleted whether the document no longer exists
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "DocumentReference", description = "A document a change refers to; it may have been deleted since.")
    public record DocumentReference(
            @Schema(description = "The document id.") @NotNull UUID id,
            @Schema(description = "The current name; for a deleted document the name it had at the time of this "
                    + "change.", example = "Main table") @NotNull String name,
            @Schema(description = "True if the document no longer exists, so there is nothing to open.")
            boolean deleted) {
    }

    /**
     * A folder a recorded change is about.
     *
     * @param id      the folder id
     * @param name    the current name, or the name at the time for a deleted folder
     * @param deleted whether the folder no longer exists
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderReference", description = "A folder a change is about.")
    public record FolderReference(
            @Schema(description = "The folder id.") @NotNull UUID id,
            @Schema(description = "The current name; for a deleted folder the name it had at the time of this "
                    + "change.", example = "Sonnenbach") @NotNull String name,
            @Schema(description = "True if the folder no longer exists.") boolean deleted) {
    }

    /**
     * A file a recorded change is about.
     *
     * @param id   the file id
     * @param name the file's name at the time of the change
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FileReference", description = "A file a change is about: anything in the tree that is not a "
            + "document.")
    public record FileReference(
            @Schema(description = "The file id.") @NotNull UUID id,
            @Schema(description = "The name at the time of this change.", example = "forest_terrain.png")
            @NotNull String name) {
    }

    /**
     * Where a move started or ended.
     *
     * @param folder   the folder, or {@code null} for the top of the project or a folder the reader may not see
     * @param location the folder's place for people, empty at the top or when hidden
     * @param hidden   whether the place is a folder the reader may not see or one that no longer exists
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ChangePlace", description = "Where a move started or ended.")
    public record Place(
            @Schema(description = "The folder; null at the top of the project, or when hidden is true.",
                    nullable = true) @Nullable UUID folder,
            @Schema(description = "The folder's place for people, its folders joined by ' › '; empty at the top or "
                    + "when hidden is true.", example = "Chapters › 01") @NotNull String location,
            @Schema(description = "True if the place is a folder the reader may not see or that no longer exists; "
                    + "nothing more is said about it.") boolean hidden) {
    }

    /**
     * One recorded change of a document or a folder.
     *
     * @param id           the change id, the cursor for the next page
     * @param kind         what happened
     * @param at           when it happened
     * @param user         who did it, or {@code null} if the account no longer exists
     * @param project      the project
     * @param document     the document, or {@code null} for a change of a folder
     * @param module       the module that owns the document type, or {@code null} for a folder
     * @param type         the document type within the module, or {@code null} for a folder
     * @param folder       the folder, for a change of a folder; {@code null} otherwise
     * @param file         the file, for a change of a file; {@code null} otherwise
     * @param previousName the name before a rename, or {@code null}
     * @param from         where a move started, or {@code null} for other changes
     * @param to           where a move ended, or {@code null} for other changes
     * @param agent        the agent that made the change for the user, or {@code null} when the user made it
     *                     themselves
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "DocumentChange", description = "One change of a document or a folder by a user.")
    public record Change(
            @Schema(description = "The change id; pass the id of the last change of a page as 'before' to get the "
                    + "next, older page.") @NotNull UUID id,
            @Schema(description = "What happened. To a document: CREATED (with the initial content of the type), "
                    + "IMPORTED (from a project archive), UPDATED (the content was replaced), RENAMED, MOVED (into "
                    + "another folder), DELETED, or RESTORED (by undoing the deletion of its folder). To a folder: "
                    + "FOLDER_CREATED, FOLDER_RENAMED, FOLDER_MOVED, FOLDER_DELETED, FOLDER_RESTORED. To a file: "
                    + "FILE_ADDED, FILE_REPLACED (a new revision), FILE_RENAMED, FILE_MOVED, FILE_DELETED. On a "
                    + "document's comments: COMMENT_ADDED (a new thread), COMMENT_REPLIED, COMMENT_RESOLVED, "
                    + "COMMENT_REOPENED. More kinds may follow.", example = "UPDATED") @NotNull ChangeKind kind,
            @Schema(description = "When it happened.") @NotNull Instant at,
            @Schema(description = "Who did it; changes made with an API token count as the token's user. Absent "
                    + "only if the account no longer exists.", nullable = true)
            @Nullable AccountViews.UserReference user,
            @Schema(description = "The project.") @NotNull ProjectReference project,
            @Schema(description = "The document; null for a change of a folder.", nullable = true)
            @Nullable DocumentReference document,
            @Schema(description = "The module that owns the document type; null for a folder.", nullable = true,
                    example = "acme.quests") @Nullable String module,
            @Schema(description = "The document type within the module; null for a folder.", nullable = true,
                    example = "table") @Nullable String type,
            @Schema(description = "The folder, for a change of a folder; null for a change of a document.",
                    nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable FolderReference folder,
            @Schema(description = "The file, for a change of a file; absent otherwise.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable FileReference file,
            @Schema(description = "The name before, for RENAMED and FOLDER_RENAMED; absent otherwise.",
                    nullable = true, example = "Harbor") @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable String previousName,
            @Schema(description = "Where the move started, for MOVED and FOLDER_MOVED; absent otherwise.",
                    nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Place from,
            @Schema(description = "Where the move ended, for MOVED and FOLDER_MOVED; absent otherwise.",
                    nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Place to,
            @Schema(description = "The agent that made the change for the user; absent when the user made it "
                    + "themselves.", nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable AgentView agent) {

        /**
         * Describes a change the user made themselves.
         *
         * @param id           the change id
         * @param kind         what happened
         * @param at           when it happened
         * @param user         who did it, or {@code null} if the account no longer exists
         * @param project      the project
         * @param document     the document, or {@code null} for a change of a folder
         * @param module       the module that owns the document type, or {@code null} for a folder
         * @param type         the document type within the module, or {@code null} for a folder
         * @param folder       the folder, for a change of a folder; {@code null} otherwise
         * @param file         the file, for a change of a file; {@code null} otherwise
         * @param previousName the name before a rename, or {@code null}
         * @param from         where a move started, or {@code null} for other changes
         * @param to           where a move ended, or {@code null} for other changes
         */
        public Change(@NotNull final UUID id,
                      @NotNull final ChangeKind kind,
                      @NotNull final Instant at,
                      @Nullable final AccountViews.UserReference user,
                      @NotNull final ProjectReference project,
                      @Nullable final DocumentReference document,
                      @Nullable final String module,
                      @Nullable final String type,
                      @Nullable final FolderReference folder,
                      @Nullable final FileReference file,
                      @Nullable final String previousName,
                      @Nullable final Place from,
                      @Nullable final Place to) {
            this(id, kind, at, user, project, document, module, type, folder, file, previousName, from, to, null);
        }
    }

    /**
     * A document the user worked on recently.
     *
     * @param document  the document with its progress
     * @param project   the project of the document
     * @param touchedAt when the user last opened or changed it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "RecentDocument", description = "A document the user recently opened or changed.")
    public record RecentDocument(
            @Schema(description = "The document, with who last changed it and its progress.")
            @NotNull DocumentViews.Summary document,
            @Schema(description = "The project of the document.") @NotNull ProjectReference project,
            @Schema(description = "When the user last opened the document in the browser or changed it.")
            @NotNull Instant touchedAt) {
    }

    /**
     * The document changes per day, in series.
     *
     * @param days   the dates of the days as {@code YYYY-MM-DD}, oldest first, today last
     * @param series one series per group key that has changes in the window, ordered by key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "DailyActivity", description = "The number of document changes per day, one series per group.")
    public record Daily(
            @ArraySchema(arraySchema = @Schema(description = "The local dates of the days in the requested time zone, "
                    + "oldest first and today last; as many as requested."),
                    schema = @Schema(example = "2026-11-25", format = "date"))
            @NotNull @Unmodifiable List<String> days,
            @ArraySchema(arraySchema = @Schema(description = "One series per group key with at least one change in "
                    + "the window, ordered by key; empty if nothing changed."))
            @NotNull @Unmodifiable List<Series> series) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a component is {@code null} or a list contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Daily {
            days = List.copyOf(Objects.requireNonNull(days, "days"));
            series = List.copyOf(Objects.requireNonNull(series, "series"));
        }
    }

    /**
     * The changes of one group per day.
     *
     * @param key    the stable key of the group
     * @param label  the text users see for the group
     * @param counts the number of changes per day, aligned with {@link Daily#days()}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ActivitySeries", description = "The changes of one group per day.")
    public record Series(
            @Schema(description = "The stable key of the group: the module id for MODULE, the project id for "
                    + "PROJECT, the username for USER (empty for changes whose account no longer exists), the kind "
                    + "of change for KIND.", example = "acme.quests") @NotNull String key,
            @Schema(description = "The text to show for the group: the module's display name (its id if the module "
                    + "is not installed), the project's current name, the user's display name (empty for changes "
                    + "whose account no longer exists), or the kind of change.", example = "Translation")
            @NotNull String label,
            @ArraySchema(arraySchema = @Schema(description = "The number of changes per day, one per entry of days "
                    + "and in the same order."), schema = @Schema(example = "3"))
            @NotNull @Unmodifiable List<Long> counts) {

        /**
         * Copies the counts.
         *
         * @throws NullPointerException if a component is {@code null} or the counts contain {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Series {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(label, "label");
            counts = List.copyOf(Objects.requireNonNull(counts, "counts"));
        }
    }

    /**
     * A visit of the user to a project.
     *
     * @param previousVisitAt when the visit before the current one ended, or {@code null} on the first visit
     * @param startedAt       when the current visit began
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectVisit", description = "The user's visit to a project: when the one before ended and when "
            + "this one began.")
    public record Visit(
            @Schema(description = "When the user's previous visit to the project ended: the time of their last "
                    + "request before the pause that ended it. Null on the very first visit. It stays the same for "
                    + "the whole current visit, so every tab and every reload agrees on what is new. Pass it as "
                    + "'since' to the changes.", nullable = true) @Nullable Instant previousVisitAt,
            @Schema(description = "When the current visit began, that is, the first request after a pause of more "
                    + "than 30 minutes.") @NotNull Instant startedAt) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code startedAt} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Visit {
            Objects.requireNonNull(startedAt, "startedAt");
        }
    }

    /**
     * What one person changed in one document.
     *
     * @param documentId the document
     * @param user       the person, or {@code null} if their account no longer exists
     * @param changes    how many different properties of the content changed
     * @param latestAt   when the latest of the changes happened
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "DocumentChanges", description = "What one person changed in one document.")
    public record DocumentChanges(
            @Schema(description = "The document id.") @NotNull UUID documentId,
            @Schema(description = "Who changed it, with their display name and color place. Absent if the account "
                    + "no longer exists.", nullable = true) @Nullable HistoryViews.Person user,
            @Schema(description = "How many different properties of the document's content changed, each counted "
                    + "once however often it changed. What a property is depends on the module; for a table it is "
                    + "one cell or one text.", example = "18") int changes,
            @Schema(description = "When the latest of the changes happened.") @NotNull Instant latestAt) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code documentId} or {@code latestAt} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DocumentChanges {
            Objects.requireNonNull(documentId, "documentId");
            Objects.requireNonNull(latestAt, "latestAt");
        }
    }

    /**
     * What other people changed in a project after a time.
     *
     * @param since   the time the changes are counted from, or {@code null} if there was none
     * @param entries the changes per document and person, the most recent first
     * @param tree    what changed in the project's tree, the newest first
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectChanges", description = "What other people changed in a project after a time.")
    public record ProjectChanges(
            @Schema(description = "The time the changes are counted from: the 'since' of the request, or the "
                    + "user's previous visit. Null if there is none, on the user's first visit, and then there are "
                    + "no entries.", nullable = true) @Nullable Instant since,
            @ArraySchema(arraySchema = @Schema(description = "One entry per document and person who changed it after "
                    + "'since', the most recently changed first. The user's own changes are left out. Empty if "
                    + "nothing changed."))
            @NotNull @Unmodifiable List<DocumentChanges> entries,
            @ArraySchema(arraySchema = @Schema(description = "What other people changed in the project's tree after "
                    + "'since', the newest first, at most 200: documents renamed (RENAMED), moved (MOVED), deleted "
                    + "(DELETED) or restored (RESTORED), and folders created, renamed, moved, deleted or restored "
                    + "(the FOLDER_ kinds), files (the FILE_ kinds), and comments written, replied to, resolved or "
                    + "reopened (the COMMENT_ kinds), each as GET /api/v1/changes describes it. Only what the user "
                    + "sees is listed: a change inside a folder hidden from them is left out, and where a move started "
                    + "or ended is named only when they see that folder. The user's own changes are left out. Empty "
                    + "if nothing changed."))
            @NotNull @Unmodifiable List<Change> tree) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a list is {@code null} or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ProjectChanges {
            entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
            tree = List.copyOf(Objects.requireNonNull(tree, "tree"));
        }
    }
}
