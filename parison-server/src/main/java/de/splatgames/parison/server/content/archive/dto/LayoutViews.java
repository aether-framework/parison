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

package de.splatgames.parison.server.content.archive.dto;

import de.splatgames.parison.server.common.names.PathProblem;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The response bodies of bringing a directory layout from elsewhere into a new project.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.archive.web.v1.LayoutImportController
 */
public final class LayoutViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private LayoutViews() {
    }

    /**
     * What an upload would become.
     *
     * @param kind          {@code layout} for files to bring in, {@code parison-archive} for a project archive
     *                      exported by Parison, which belongs to the archive import
     * @param suggestedName the name of the directory everything lay in, as a name for the project, or {@code null}
     * @param folders       the folders that appear, by path
     * @param items         the files and directories and what becomes of each
     * @param skipped       the entries that cannot be read as files
     * @param systemFiles   how many files operating systems and version control added were left out
     * @param problem       why the upload cannot be imported as planned, or {@code null}
     * @param problemType   the problem type URI of {@code problem}, such as {@code urn:parison:problem:path-limit}, or
     *                      {@code null}
     * @param problemPlaces for a {@code path-limit} problem, the places beyond the limits, sorted by path, at most
     *                      20; empty otherwise
     * @param counts        how many candidates become what
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "LayoutPreview", description = "What an upload of files from elsewhere would become in a new "
            + "project. Nothing is created until the import.")
    public record Preview(
            @Schema(description = "layout for files to bring in; parison-archive for a project archive exported by "
                    + "Parison (project.json and .parison/ at its top), which the archive import restores with "
                    + "everything Parison keeps, so the client offers that instead.",
                    allowableValues = {"layout", "parison-archive"}) @NotNull String kind,
            @Schema(description = "The name of the one directory everything lay in, as when a folder was zipped; it "
                    + "is left out of the paths and suggested as the project name.", nullable = true)
            @Nullable String suggestedName,
            @ArraySchema(arraySchema = @Schema(description = "The folders that appear, by path, sorted: the "
                    + "directories above something that is imported, and the directories the upload holds empty."))
            @NotNull @Unmodifiable List<String> folders,
            @ArraySchema(arraySchema = @Schema(description = "Every file and every directory a module claims as "
                    + "a whole, directories before the files of their parent, both sorted by path."))
            @NotNull @Unmodifiable List<Item> items,
            @ArraySchema(arraySchema = @Schema(description = "Entries that cannot be read as files, such as "
                    + "symbolic links; they are never imported."))
            @NotNull @Unmodifiable List<Skipped> skipped,
            @Schema(description = "How many files operating systems and version control added on their own "
                    + "(__MACOSX, .DS_Store, Thumbs.db, .git and the like) were left out.") int systemFiles,
            @Schema(description = "Why the upload cannot be imported as planned, an English sentence; null if it "
                    + "can be, once every conflict is chosen.", nullable = true) @Nullable String problem,
            @Schema(description = "The problem type URI of problem, such as urn:parison:problem:path-limit, or null.",
                    nullable = true)
            @Nullable String problemType,
            @ArraySchema(arraySchema = @Schema(description = "For a path-limit problem, the places beyond the limits, "
                    + "sorted by exported path, at most 20; empty otherwise."))
            @NotNull @Unmodifiable List<PathProblem.Place> problemPlaces,
            @Schema(description = "How many candidates become what.") @NotNull Counts counts) {

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if a component other than the nullable ones is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Preview {
            Objects.requireNonNull(kind, "kind");
            folders = List.copyOf(folders);
            items = List.copyOf(items);
            skipped = List.copyOf(skipped);
            problemPlaces = List.copyOf(problemPlaces);
            Objects.requireNonNull(counts, "counts");
        }
    }

    /**
     * A file or directory of an upload and what becomes of it.
     *
     * @param path      the path in the upload
     * @param directory whether it is a directory a module claims as one document
     * @param size      the bytes of the file, or of every file below the directory
     * @param folder    the path of the folder it lands in, empty at the top
     * @param name      the name it gets
     * @param claims    the formats that recognize it
     * @param choice    a claim's key, {@code keep}, {@code skip}, or {@code null} while a conflict is open
     * @param status    {@code recognized}, {@code conflict} or {@code unknown}
     * @param problem   why it can only be left out or why reading it failed, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "LayoutItem", description = "A file or directory of an upload and what becomes of it.")
    public record Item(
            @Schema(description = "The path in the upload.", example = "Sonnenbach/Signposts.csv") @NotNull String path,
            @Schema(description = "Whether it is a directory that a module claims as one document, such as a table "
                    + "with one YAML file per language.") boolean directory,
            @Schema(description = "The bytes of the file, or of every file below the directory.", example = "1834")
            long size,
            @Schema(description = "The path of the folder it lands in; empty at the top of the project.",
                    example = "Sonnenbach") @NotNull String folder,
            @Schema(description = "The name it gets in the tree: a document is named after its file without the "
                    + "recognized extension or after its directory, a kept file keeps its whole name. A name taken "
                    + "in the folder gets \" (2)\" at the import.", example = "Signposts") @NotNull String name,
            @ArraySchema(arraySchema = @Schema(description = "The formats that recognize it, in module, type and "
                    + "format order; empty if none does."))
            @NotNull @Unmodifiable List<Claim> claims,
            @Schema(description = "What becomes of it: the key of a claim, keep (stored as it is, returned by every "
                    + "export), skip (left out), or null while several modules claim it and the person has not "
                    + "chosen.", nullable = true, example = "core.translation:table:csv") @Nullable String choice,
            @Schema(description = "recognized if a module takes it, conflict if several claim it and none is chosen, "
                    + "unknown if none claims it.", allowableValues = {"recognized", "conflict", "unknown"})
            @NotNull String status,
            @Schema(description = "Why it can only be left out (name: its name or a folder's above it breaks the "
                    + "rules of names in the tree) or why its module could not read it, an English sentence; null "
                    + "if there is none.", nullable = true) @Nullable String problem) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component other than the nullable ones is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Item {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(folder, "folder");
            Objects.requireNonNull(name, "name");
            claims = List.copyOf(claims);
            Objects.requireNonNull(status, "status");
        }
    }

    /**
     * A format that recognizes a file or directory.
     *
     * @param key    the key a choice names it by, {@code <module>:<type>:<format>}
     * @param module the module id
     * @param type   the document type's name within the module
     * @param format the format's name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "LayoutClaim", description = "A format that recognizes a file or directory; the client names it by "
            + "the module's, type's and format's display names from GET /api/v1/modules.")
    public record Claim(
            @Schema(description = "The key a choice names it by.", example = "core.translation:table:csv")
            @NotNull String key,
            @Schema(description = "The module id.", example = "core.translation") @NotNull String module,
            @Schema(description = "The document type's name within the module.", example = "table")
            @NotNull String type,
            @Schema(description = "The format's name.", example = "csv") @NotNull String format) {
    }

    /**
     * An entry of an upload that cannot be read as a file.
     *
     * @param path   the path in the upload
     * @param reason why, {@code link} for a symbolic link
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "LayoutSkipped", description = "An entry of an upload that cannot be read as a file.")
    public record Skipped(
            @Schema(description = "The path in the upload.") @NotNull String path,
            @Schema(description = "Why: link for a symbolic link.", allowableValues = {"link"})
            @NotNull String reason) {
    }

    /**
     * How many candidates of an upload become what.
     *
     * @param documents how many become documents
     * @param kept      how many are kept as they are
     * @param skipped   how many are left out
     * @param conflicts how many still need a choice
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "LayoutCounts", description = "How many candidates of an upload become what.")
    public record Counts(
            @Schema(description = "How many become documents.") int documents,
            @Schema(description = "How many are kept as they are.") int kept,
            @Schema(description = "How many are left out.") int skipped,
            @Schema(description = "How many still need a choice.") int conflicts) {
    }

    /**
     * The project an import of files created.
     *
     * @param id        the project id
     * @param name      the project name
     * @param documents how many documents it has
     * @param folders   how many folders it has
     * @param keptFiles how many files it keeps as they are
     * @param notes     everything the import changed, such as a name a number was added to
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "LayoutImported", description = "The project an import of files created.")
    public record Imported(
            @Schema(description = "The project id.") @NotNull UUID id,
            @Schema(description = "The project name.") @NotNull String name,
            @Schema(description = "How many documents it has.") int documents,
            @Schema(description = "How many folders it has.") int folders,
            @Schema(description = "How many files it keeps as they are.") int keptFiles,
            @ArraySchema(arraySchema = @Schema(description = "Everything the import changed, such as a name a "
                    + "number was added to; each note's kind says what, its text says it in English."))
            @NotNull @Unmodifiable List<ArchiveViews.Note> notes) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Imported {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            notes = List.copyOf(notes);
        }
    }
}
