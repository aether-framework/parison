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

package de.splatgames.parison.server.content.folder.dto;

import de.splatgames.parison.server.identity.account.dto.AccountViews;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The request and response bodies of the folder endpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.folder.web.v1.FolderController
 */
public final class FolderViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private FolderViews() {
    }

    /**
     * A folder as the tree lists it.
     *
     * @param id               the folder id
     * @param parent           the folder it sits in, or {@code null} at the top of the project
     * @param name             the name people see
     * @param version          the version to send with a change
     * @param viewRestricted   whether only some people see the folder
     * @param changeRestricted whether only some people change it
     * @param canChange        whether the person asking may change what is in it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Folder", description = "A folder of a project's tree.")
    public record Folder(
            @Schema(description = "The folder id; it never changes.") @NotNull UUID id,
            @Schema(description = "The folder it sits in; null at the top of the project.", nullable = true)
            @Nullable UUID parent,
            @Schema(description = "The name people see.", example = "Sonnenbach") @NotNull String name,
            @Schema(description = "The version to send with a change.", example = "0") long version,
            @Schema(description = "Whether only chosen teams and people, and the project's owners and "
                    + "administrators, see the folder and everything below it.") boolean viewRestricted,
            @Schema(description = "Whether only chosen teams and people, and the project's owners and "
                    + "administrators, change the folder and everything below it.") boolean changeRestricted,
            @Schema(description = "Whether the person asking may create, change, move and delete things in this "
                    + "folder: their role is EDITOR or above and no folder rule on the way down leaves them out.")
            boolean canChange) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code id} or {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Folder {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * A project's folder tree as one person sees it.
     *
     * @param folders   the folders the person sees
     * @param canChange whether the person may change what is at the top of the project
     * @param limits    the limits on exported paths
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTree", description = "The folders of a project the person asking sees.")
    public record Tree(
            @ArraySchema(arraySchema = @Schema(description = "The folders, in id order; a folder the person may not "
                    + "see is left out together with everything below it. Documents name their folder in "
                    + "DocumentSummary.folder."))
            @NotNull @Unmodifiable List<Folder> folders,
            @Schema(description = "Whether the person may create and change things at the top of the project.")
            boolean canChange,
            @Schema(description = "The limits on exported paths.") @NotNull Limits limits) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Tree {
            folders = List.copyOf(Objects.requireNonNull(folders, "folders"));
            Objects.requireNonNull(limits, "limits");
        }
    }

    /**
     * The limits a project keeps on exported paths.
     *
     * @param maxDepth  how deep folders may be nested
     * @param maxLength how many characters an exported path may have
     * @param lifted    whether the project lifted the limits
     * @param liftedAt  when, or {@code null}
     * @param liftedBy  by whom, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PathLimits", description = "The limits that keep a project's export usable on Windows, where a "
            + "path may still have at most 260 characters including the folder it is unpacked into.")
    public record Limits(
            @Schema(description = "How deep folders may be nested; a folder at the top has depth 1.", example = "12")
            int maxDepth,
            @Schema(description = "How many characters the exported path of a folder or a document may have: its "
                    + "folders and its name, each escaped for every operating system, joined by '/'. A format adds "
                    + "its extension or file names below that.", example = "200") int maxLength,
            @Schema(description = "Whether the project lifted the limits; then nothing is refused, and an export "
                    + "may fail to unpack on Windows.") boolean lifted,
            @Schema(description = "When the limits were lifted; null while they apply.", nullable = true)
            @Nullable Instant liftedAt,
            @Schema(description = "Who lifted them; null while they apply or if the account was removed.",
                    nullable = true) @Nullable AccountViews.UserReference liftedBy) {
    }

    /**
     * The body of a request that creates a folder.
     *
     * @param parent the folder to create it in, or {@code null} for the top
     * @param name   the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CreateFolder", description = "Creates an empty folder.")
    public record Create(
            @Schema(description = "The folder to create it in; absent or null for the top of the project.",
                    nullable = true) @Nullable UUID parent,
            @Schema(description = "The name: 1 to 100 characters, no white space at either end, no control "
                    + "characters, no / or \\, not only dots; unique in its folder across folders and documents, "
                    + "ignoring case.", example = "Sonnenbach", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String name) {
    }

    /**
     * The body of a request that renames or moves a folder, or both at once.
     *
     * @param name    the new name, or {@code null} to keep it
     * @param parent  the new parent: absent to stay, JSON {@code null} for the top, or a folder id
     * @param version the version the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ChangeFolder", description = "Renames a folder, moves it, or both, as one change.")
    public record Change(
            @Schema(description = "The new name, under the rules of CreateFolder.name; absent to keep the name.",
                    nullable = true, example = "Hafen") @Nullable String name,
            @Schema(description = "Where to move the folder: absent to leave it where it is, null for the top of "
                    + "the project, or the id of a folder. A folder cannot move into itself or a folder below it.",
                    nullable = true, implementation = UUID.class) @Nullable JsonNode parent,
            @Schema(description = "The version the client read, a whole JSON number; the change fails with 409 "
                    + "urn:parison:problem:version-conflict if it is outdated.", example = "0",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Long version) {
    }

    /**
     * What a folder holds, as the delete dialog names it before it asks.
     *
     * @param documents how many documents are in the folder and below it
     * @param folders   how many folders are below it
     * @param files     how many files are in the folder and below it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderContents", description = "How much a folder holds, counting everything below it that the "
            + "person sees.")
    public record Contents(
            @Schema(description = "How many documents are in the folder and its subfolders.", example = "4")
            int documents,
            @Schema(description = "How many folders are below it.", example = "1") int folders,
            @Schema(description = "How many files (everything in the tree that is not a document) are in the folder "
                    + "and its subfolders.", example = "2") int files) {
    }

    /**
     * Something a deletion renamed because its name was taken where it moved.
     *
     * @param id       what was renamed
     * @param folder   whether it is a folder; {@code false} for a document
     * @param name     the name before
     * @param renamed  the name now
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "RenamedEntry", description = "A folder or document renamed because its name was taken in the "
            + "folder it moved to.")
    public record Renamed(
            @Schema(description = "The id of the folder or document.") @NotNull UUID id,
            @Schema(description = "Whether it is a folder; false for a document.") boolean folder,
            @Schema(description = "The name before.", example = "Harbor") @NotNull String name,
            @Schema(description = "The name now: the name before with a number added.", example = "Harbor (2)")
            @NotNull String renamed) {
    }

    /**
     * The answer to a folder deletion.
     *
     * @param deletion  the id that undoes it
     * @param mode      {@code KEEP} or {@code EVERYTHING}
     * @param documents how many documents were deleted, or moved for {@code KEEP}
     * @param folders   how many folders below were deleted, or moved for {@code KEEP}
     * @param renamed   what was renamed to avoid a clash, only what the person sees
     * @param notListed how many more things were renamed to avoid a clash and are not listed, because the person does
     *                  not see them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderDeleted", description = "What a folder deletion did, with the id that undoes it.")
    public record Deleted(
            @Schema(description = "Send this id to POST /api/v1/projects/{projectId}/folders/deletions/{deletion}"
                    + "/undo to undo the deletion; it can be undone for a day.") @NotNull UUID deletion,
            @Schema(description = "KEEP: the contents moved to the folder above. EVERYTHING: the contents were "
                    + "deleted too.", example = "KEEP") @NotNull String mode,
            @Schema(description = "How many documents moved up (KEEP) or were deleted (EVERYTHING).", example = "3")
            int documents,
            @Schema(description = "How many folders moved up (KEEP) or were deleted (EVERYTHING), not counting the "
                    + "deleted folder itself.", example = "1") int folders,
            @ArraySchema(arraySchema = @Schema(description = "What was renamed when it moved up because its name was "
                    + "taken there; empty for EVERYTHING."))
            @NotNull @Unmodifiable List<Renamed> renamed,
            @Schema(description = "How many more things were renamed when they moved up and are not listed, without "
                    + "names, because the person does not see them. 0 for EVERYTHING.", example = "0")
            int notListed) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Deleted {
            Objects.requireNonNull(deletion, "deletion");
            Objects.requireNonNull(mode, "mode");
            renamed = List.copyOf(Objects.requireNonNull(renamed, "renamed"));
        }
    }

    /**
     * Something a deletion moved up that its undo did not fully give back, because it was changed since.
     *
     * @param id    what it is
     * @param entry {@code folder}, {@code document} or {@code file}
     * @param name  its name now
     * @param why   {@code RENAMED}: it moved back but keeps the name it was given since, with a number added if that
     *              name was taken in the restored folder; {@code MOVED}: it was moved elsewhere since, by a person or
     *              by another deletion, and stays there
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "RestoreKept", description = "A folder, document or file that a deletion moved up and that was "
            + "changed since, so the undo left that change in place.")
    public record Kept(
            @Schema(description = "The id of the folder, document or file.") @NotNull UUID id,
            @Schema(description = "What it is.", allowableValues = {"folder", "document", "file"}, example = "document")
            @NotNull String entry,
            @Schema(description = "Its name now.", example = "Harbor") @NotNull String name,
            @Schema(description = "RENAMED: it moved back into the folder but keeps the name it was given after the "
                    + "deletion, with a number added if that name was taken there. MOVED: it was moved elsewhere after "
                    + "the deletion, by a person or by another deletion, and stays there.",
                    allowableValues = {"RENAMED", "MOVED"}, example = "RENAMED")
            @NotNull String why) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Kept {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(entry, "entry");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(why, "why");
        }
    }

    /**
     * The answer to undoing a folder deletion.
     *
     * @param folder    the folder, back again
     * @param documents how many documents came back or moved back
     * @param renamed   whether the folder came back with another name, because its name was taken
     * @param kept      what the deletion moved up and was changed since, which the undo left as it is now; only
     *                  what the person sees
     * @param notListed how many more things the deletion moved up were changed since and are not listed, because the
     *                  person does not see them where they are or they are gone
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderRestored", description = "The folder an undo brought back.")
    public record Restored(
            @Schema(description = "The folder, with its id, rules and history as before.") @NotNull Folder folder,
            @Schema(description = "How many documents came back (EVERYTHING) or moved back into it (KEEP).",
                    example = "3") int documents,
            @Schema(description = "Whether the folder came back with a number added to its name, because the name "
                    + "was taken in the meantime.") boolean renamed,
            @ArraySchema(arraySchema = @Schema(description = "For a deletion that kept the contents: what moved up "
                    + "and was renamed or moved elsewhere after the deletion. The undo keeps such a name and leaves "
                    + "such a place, and lists them here; only what the person sees. Empty for EVERYTHING."))
            @NotNull @Unmodifiable List<Kept> kept,
            @Schema(description = "For a deletion that kept the contents: how many more things that moved up were "
                    + "changed since and are not listed, without names, because the person does not see them where "
                    + "they are, or they went to the trash or were deleted. 0 for EVERYTHING.", example = "0")
            int notListed) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Restored {
            Objects.requireNonNull(folder, "folder");
            kept = List.copyOf(Objects.requireNonNull(kept, "kept"));
        }
    }

    /**
     * A folder, document or file a request names, with the version the client read.
     *
     * @param entry   {@code folder}, {@code document} or {@code file}
     * @param id      its id
     * @param version the version the client read
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "EntryReference", description = "A folder, document or file of the tree, with the version the "
            + "client read.")
    public record EntryReference(
            @Schema(description = "What it is.", allowableValues = {"folder", "document", "file"}, example = "document")
            @Nullable String entry,
            @Schema(description = "Its id.") @Nullable UUID id,
            @Schema(description = "The version the client read.", example = "3") @Nullable Long version) {
    }

    /**
     * One move of a request that moves several entries together.
     *
     * @param entry   {@code folder}, {@code document} or {@code file}
     * @param id      its id
     * @param folder  the folder it goes into, or {@code null} for the top of the project
     * @param version the version the client read
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "EntryMove", description = "A folder, document or file and the folder it goes into.")
    public record EntryMove(
            @Schema(description = "What it is.", allowableValues = {"folder", "document", "file"}, example = "document")
            @Nullable String entry,
            @Schema(description = "Its id.") @Nullable UUID id,
            @Schema(description = "The folder it goes into; null or absent for the top of the project.",
                    nullable = true) @Nullable UUID folder,
            @Schema(description = "The version the client read.", example = "3") @Nullable Long version) {
    }

    /**
     * A request to move several entries as one change.
     *
     * @param moves the moves, in the order they are made
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "MoveEntries", description = "Folders, documents and files to move as one change: all of them "
            + "move, or none does.")
    public record MoveEntries(
            @ArraySchema(arraySchema = @Schema(description = "The moves, at most 500, each entry once. Each may go to "
                    + "its own folder, so the answer's places, sent back, undo the change."))
            @Nullable List<EntryMove> moves) {
    }

    /**
     * An entry after a move of several.
     *
     * @param entry   {@code folder}, {@code document} or {@code file}
     * @param id      its id
     * @param folder  the folder it is in now, or {@code null} at the top
     * @param from    the folder it was in, or {@code null} for the top
     * @param name    its name
     * @param version its version now
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "MovedEntry", description = "A folder, document or file after a move of several.")
    public record MovedEntry(
            @Schema(description = "What it is.", example = "document") @NotNull String entry,
            @Schema(description = "Its id.") @NotNull UUID id,
            @Schema(description = "The folder it is in now; null at the top of the project.", nullable = true)
            @Nullable UUID folder,
            @Schema(description = "The folder it was in; null for the top of the project. Moving it back there with "
                    + "the new version undoes the move.", nullable = true) @Nullable UUID from,
            @Schema(description = "Its name.", example = "Harbor") @NotNull String name,
            @Schema(description = "Its version now, to send with the next change.", example = "4") long version) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code entry}, {@code id} or {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public MovedEntry {
            Objects.requireNonNull(entry, "entry");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * The answer to moving several entries.
     *
     * @param moved the entries after the move, in the order of the request
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "EntriesMoved", description = "The folders, documents and files after a move of several.")
    public record EntriesMoved(
            @ArraySchema(arraySchema = @Schema(description = "The entries after the move, in the order of the "
                    + "request."))
            @NotNull @Unmodifiable List<MovedEntry> moved) {

        /**
         * Validates the component and copies the list.
         *
         * @throws NullPointerException if {@code moved} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public EntriesMoved {
            moved = List.copyOf(Objects.requireNonNull(moved, "moved"));
        }
    }

    /**
     * A request to delete several folders, documents and files as one deletion.
     *
     * @param entries        what to delete
     * @param force          whether to delete files that documents outside the deletion use; {@code null} for no
     * @param confirmedUsers the documents outside the deletion that are built on what it takes and were shown to
     *                       the person; {@code null} if none were
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "DeleteEntries", description = "Folders, documents and files to delete together, so that one "
            + "undo brings them all back.")
    public record DeleteEntries(
            @ArraySchema(arraySchema = @Schema(description = "What to delete, at most 500 entries, each once. A "
                    + "folder goes with everything inside it; an entry inside a folder that is deleted too is "
                    + "simply part of that folder."))
            @Nullable List<EntryReference> entries,
            @Schema(description = "Delete files that documents outside the deletion use; only for owners and "
                    + "administrators. Absent or false refuses such a deletion with urn:parison:problem:file-in-use.",
                    nullable = true) @Nullable Boolean force,
            @ArraySchema(arraySchema = @Schema(description = "The ids of the documents a refusal with "
                    + "urn:parison:problem:document-in-use named, once the person decided that each of them keeps what "
                    + "it was given by a document that goes. A document built on it that is missing here refuses the "
                    + "deletion again. Absent if nothing was decided.", nullable = true))
            @Nullable List<UUID> confirmedUsers) {
    }

    /**
     * The answer to deleting several entries at once.
     *
     * @param deletion  the id that undoes it
     * @param folders   how many folders went, those below the chosen ones included
     * @param documents how many documents went, those inside the chosen folders included
     * @param files     how many files went, those inside the chosen folders included
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "EntriesDeleted", description = "What deleting several entries did, with the id that undoes it.")
    public record EntriesDeleted(
            @Schema(description = "Send this id to POST /api/v1/projects/{projectId}/entries/deletions/{deletion}/undo "
                    + "to bring everything back; it can be undone once, for a day.") @NotNull UUID deletion,
            @Schema(description = "How many folders went, those below the chosen ones included.", example = "2")
            int folders,
            @Schema(description = "How many documents went, those inside the chosen folders included.",
                    example = "5") int documents,
            @Schema(description = "How many files went, those inside the chosen folders included.",
                    example = "1") int files) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code deletion} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public EntriesDeleted {
            Objects.requireNonNull(deletion, "deletion");
        }
    }

    /**
     * The answer to undoing a deletion of several entries.
     *
     * @param folders   how many folders came back
     * @param documents how many documents came back
     * @param files     how many files came back
     * @param renamed   how many of the chosen entries came back with a number added to their name
     * @param kept      how many documents came back without one they were built on, with what it gave them now their
     *                  own
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "EntriesRestored", description = "What undoing a deletion of several entries brought back.")
    public record EntriesRestored(
            @Schema(description = "How many folders came back.", example = "2") int folders,
            @Schema(description = "How many documents came back.", example = "5") int documents,
            @Schema(description = "How many files came back.", example = "1") int files,
            @Schema(description = "How many of the chosen folders, documents and files came back with a number "
                    + "added to their name, because the name was taken where they came back meanwhile.",
                    example = "0") int renamed,
            @Schema(description = "How many documents came back without one they were built on, because that one was "
                    + "deleted meanwhile. What it gave them is now their own.", example = "0") int kept) {
    }

    /**
     * A team as an access rule names it.
     *
     * @param id   the team id
     * @param name the team's name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderTeam", description = "A team an access rule names.")
    public record Team(
            @Schema(description = "The team id.") @NotNull UUID id,
            @Schema(description = "The team's name.", example = "Localization") @NotNull String name) {
    }

    /**
     * One side of a folder's access: who sees it, or who changes it.
     *
     * @param restricted whether only the named teams and people are admitted
     * @param teams      the teams
     * @param people     the people
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderRestriction", description = "Who is admitted to see, or to change, a folder and "
            + "everything below it.")
    public record Restriction(
            @Schema(description = "Whether only the named teams and people, and the project's owners and "
                    + "administrators, are admitted. When false, the project role decides alone.")
            boolean restricted,
            @ArraySchema(arraySchema = @Schema(description = "The teams admitted; their members are, as far as "
                    + "their project role reaches."))
            @NotNull @Unmodifiable List<Team> teams,
            @ArraySchema(arraySchema = @Schema(description = "The people admitted, as far as their project role "
                    + "reaches."))
            @NotNull @Unmodifiable List<AccountViews.UserReference> people) {

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Restriction {
            teams = List.copyOf(Objects.requireNonNull(teams, "teams"));
            people = List.copyOf(Objects.requireNonNull(people, "people"));
        }
    }

    /**
     * A folder's access.
     *
     * @param folder    the folder
     * @param view      who sees it
     * @param change    who changes it
     * @param inherited the folders above that restrict it too, nearest first
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderAccess", description = "Who sees and who changes a folder. Rules hold for the folder and "
            + "everything below it, and a folder below can only narrow them; the project's owners and "
            + "administrators always see and change everything.")
    public record Access(
            @Schema(description = "The folder, with the version to send with a change of its access.")
            @NotNull Folder folder,
            @Schema(description = "Who sees the folder.") @NotNull Restriction view,
            @Schema(description = "Who changes what is in the folder. Someone who may not see it cannot change it "
                    + "either.") @NotNull Restriction change,
            @ArraySchema(arraySchema = @Schema(description = "The folders above that restrict this one too, nearest "
                    + "first; their rules apply in addition."))
            @NotNull @Unmodifiable List<Folder> inherited) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Access {
            Objects.requireNonNull(folder, "folder");
            Objects.requireNonNull(view, "view");
            Objects.requireNonNull(change, "change");
            inherited = List.copyOf(Objects.requireNonNull(inherited, "inherited"));
        }
    }

    /**
     * One side of a folder's access in a request.
     *
     * @param restricted whether only the named teams and people are admitted
     * @param teams      the ids of the teams, each one with a role in the project
     * @param people     the usernames of the people, each one able to reach the project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FolderRestrictionRequest", description = "Who to admit to see, or to change, a folder.")
    public record RestrictionRequest(
            @Schema(description = "Whether only the named teams and people are admitted; false lifts the "
                    + "restriction and ignores the lists.", requiredMode = Schema.RequiredMode.REQUIRED)
            boolean restricted,
            @ArraySchema(arraySchema = @Schema(description = "The ids of teams that have a role in the project; "
                    + "absent for none."))
            @Nullable List<UUID> teams,
            @ArraySchema(arraySchema = @Schema(description = "The usernames of people who reach the project; absent "
                    + "for none."))
            @Nullable List<String> people) {
    }

    /**
     * The body of a request that sets a folder's access.
     *
     * @param view    who sees it
     * @param change  who changes it
     * @param version the folder's version the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetFolderAccess", description = "Sets who sees and who changes a folder.")
    public record SetAccess(
            @Schema(description = "Who sees the folder; absent leaves it open to every member.", nullable = true)
            @Nullable RestrictionRequest view,
            @Schema(description = "Who changes it; absent leaves it to the project role.", nullable = true)
            @Nullable RestrictionRequest change,
            @Schema(description = "The folder's version the client read.", example = "0",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Long version) {
    }

    /**
     * The body of a request that lifts the path limits or makes them apply again.
     *
     * @param lifted       whether to lift them
     * @param acknowledged whether the person confirmed that an export may then fail to unpack on Windows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetPathLimits", description = "Lifts the limits on exported paths, or makes them apply again.")
    public record SetLimits(
            @Schema(description = "true lifts the limits; false makes them apply again, which only works while "
                    + "nothing in the project breaks them.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Boolean lifted,
            @Schema(description = "Must be true to lift the limits: the person confirms that an export may then "
                    + "fail to unpack on Windows. Ignored when making them apply; absent counts as false.",
                    nullable = true) @Nullable Boolean acknowledged) {
    }

    /**
     * A folder, document or file beyond the limits.
     *
     * @param id       its id
     * @param folder   whether it is a folder; {@code false} for a document or a file
     * @param entry    what it is: {@code folder}, {@code document} or {@code file}
     * @param name     its name
     * @param location where it is, for people
     * @param path     its exported path
     * @param problem  which limit it breaks, in English words
     * @param kind     which limit it breaks: {@code too-deep} or {@code too-long}
     * @param value    the measured depth in folders or length in characters
     * @param limit    the limit that value breaks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PathViolation", description = "A folder, document or file whose exported path breaks a "
            + "limit.")
    public record Violation(
            @Schema(description = "The id of the folder, document or file.") @NotNull UUID id,
            @Schema(description = "Whether it is a folder; false for a document or a file.") boolean folder,
            @Schema(description = "What it is.", allowableValues = {"folder", "document", "file"},
                    example = "document") @NotNull String entry,
            @Schema(description = "Its name.", example = "Harbor") @NotNull String name,
            @Schema(description = "The folders it sits in, for people, joined by ' › '; empty at the top.",
                    example = "Chapters › 01") @NotNull String location,
            @Schema(description = "Its exported path.", example = "Chapters/01/Harbor") @NotNull String path,
            @Schema(description = "Which limit it breaks, in English words.",
                    example = "has an exported path of 214 characters; the limit is 200") @NotNull String problem,
            @Schema(description = "Which limit it breaks: too-deep when nested deeper than the depth limit, too-long "
                    + "when its exported path is longer than the length limit.",
                    allowableValues = {"too-deep", "too-long"}, example = "too-long") @NotNull String kind,
            @Schema(description = "The measured depth in folders or length in characters.", example = "214")
            int value,
            @Schema(description = "The limit the value breaks.", example = "200") int limit) {
    }
}
