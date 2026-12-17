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

import com.fasterxml.jackson.annotation.JsonInclude;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import de.splatgames.parison.server.workspace.activity.dto.ActivityViews;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The request and response bodies of the archive and export log endpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ArchiveViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private ArchiveViews() {
    }

    /**
     * The body of an export.
     *
     * @param formats one format per document type, keyed {@code <module>:<type>}; {@code none} for Parison's data
     *                only
     * @param profile the formats per document type, keyed {@code <module>:<type>}; an empty list for Parison's data
     *                only
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ExportRequest", description = "Picks the export formats of this one export per document type; a "
            + "type the body does not name uses the project's export settings (GET /api/v1/projects/{projectId}/"
            + "export-profile). A type may be named in formats or in profile, not in both.")
    public record ExportRequest(
            @Schema(description = "One format per document type, keyed <module>:<type>, for example "
                    + "{\"acme.quests:log\": \"yaml\"}; \"none\" exports only Parison's data.", nullable = true)
            @Nullable Map<String, String> formats,
            @Schema(description = "One or more formats per document type, keyed <module>:<type>, in the order to "
                    + "write them, for example {\"acme.maps:map\": [\"tmx\", \"glazz-world\"]}; an empty list "
                    + "exports only Parison's data.", nullable = true)
            @Nullable Map<String, List<String>> profile) {

        /**
         * Creates the body of an export that picks one format per document type.
         *
         * @param formats the format per document type, or {@code null} for none
         */
        public ExportRequest(@Nullable final Map<String, String> formats) {
            this(formats, null);
        }
    }

    /**
     * The export settings of a project.
     *
     * @param formats   the saved formats per document type, as saved
     * @param effective the formats an export writes now for every document type of the project's modules
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ExportProfile", description = "The export settings of a project: which formats an export writes "
            + "per document type.")
    public record ExportProfile(
            @Schema(description = "The saved formats per document type, keyed <module>:<type>, each list in the order "
                    + "the formats are written; an empty list exports only Parison's data. Kept as saved: a format "
                    + "whose contributing module the project does not use, or that is no longer installed, stays "
                    + "here and is left out of effective until the module is back. A type missing here exports in "
                    + "its first format.", example = "{\"core.translation:table\": [\"csv\", \"tsv\"]}")
            @NotNull @Unmodifiable Map<String, List<String>> formats,
            @Schema(description = "The formats an export without a body writes now, for every document type of "
                    + "the modules the project uses, keyed <module>:<type> in key order.",
                    example = "{\"core.translation:table\": [\"csv\", \"tsv\"]}")
            @NotNull @Unmodifiable Map<String, List<String>> effective) {

        /**
         * Copies the maps, sorted by key, so they are written in key order.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ExportProfile {
            formats = Collections.unmodifiableSortedMap(new TreeMap<>(formats));
            effective = Collections.unmodifiableSortedMap(new TreeMap<>(effective));
        }
    }

    /**
     * The body that saves a project's export settings.
     *
     * @param formats the formats per document type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SaveExportProfile", description = "Replaces the export settings of a project for the document "
            + "types of the modules it uses; saved types of modules it does not use now are kept.")
    public record SaveExportProfile(
            @Schema(description = "One or more formats per document type, keyed <module>:<type>, in the order to "
                    + "write them; an empty list exports only Parison's data, and a type left out exports in its "
                    + "first format. Every format must be one of the type's own or one an installed module "
                    + "contributes to it.", example = "{\"core.translation:table\": [\"csv\", \"tsv\"]}")
            @Nullable Map<String, List<String>> formats) {
    }

    /**
     * The body that saves the formats of one document type.
     *
     * @param formats the formats in the order to write them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SaveExportFormats", description = "Replaces the export formats of one document type.")
    public record SaveExportFormats(
            @Schema(description = "The formats in the order to write them; an empty list exports only Parison's data. "
                    + "Every format must be one of the type's own or one an installed module contributes to it.",
                    example = "[\"csv\", \"tsv\"]")
            @Nullable List<String> formats) {
    }

    /**
     * A format that cannot write a document of the project, with the reason people read.
     *
     * @param type        the document type, {@code <module>:<type>}
     * @param format      the refusing format's name
     * @param contributor the id of the module that contributes the format, or {@code null} for one of the type's own
     *                    module
     * @param document    the document's id
     * @param name        the document's name
     * @param reason      why the format cannot write the document, with its translations
     * @param instead     another format of the type that writes the document, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FormatRefusal", description = "A format that cannot write a document of the project, as its module "
            + "says before anyone exports. An export leaves that format's files of the document out and lists the "
            + "same refusal in its Parison-Refused-Format header; the document's other formats and Parison's own data "
            + "are written as usual.")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record FormatRefusal(
            @Schema(description = "The document type, <module>:<type>.", example = "core.map:map") @NotNull String type,
            @Schema(description = "The refusing format's name.", example = "glazz2d-world") @NotNull String format,
            @Schema(description = "The module that contributes the format; null for a format of the type's own "
                    + "module.", example = "core.glazz2d", nullable = true) @Nullable String contributor,
            @Schema(description = "The document's id.") @NotNull UUID document,
            @Schema(description = "The document's name.", example = "Harbor") @NotNull String name,
            @Schema(description = "Why the format cannot write the document, in the module's words and their "
                    + "translations.") @NotNull ModuleInfo.Localized reason,
            @Schema(description = "Another format of the same type, offered in the project, that writes the "
                    + "document; null if the module names none.", example = "tmx", nullable = true)
            @Nullable String instead) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component but {@code contributor} and {@code instead} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FormatRefusal {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(reason, "reason");
        }
    }

    /**
     * One recorded export of a project.
     *
     * @param id        the export id
     * @param at        when the export happened
     * @param project   the exported project
     * @param user      who exported, or {@code null} if the account no longer exists
     * @param viaToken  whether the export was made with an API token
     * @param tokenName the name of the API token, or {@code null} for a browser session
     * @param formats   the format used per document type, keyed {@code <module>:<type>}, in key order; the first one
     *                  where a type was written in several
     * @param profile   every format used per document type, or {@code null} if no type was written in more than one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectExport", description = "One export of a project as an archive, by a person in the browser "
            + "or by a tool such as a CI pipeline with an API token.")
    public record ExportEntry(
            @Schema(description = "The export id.") @NotNull UUID id,
            @Schema(description = "When the export happened.") @NotNull Instant at,
            @Schema(description = "The exported project, with its current name.")
            @NotNull ActivityViews.ProjectReference project,
            @Schema(description = "Who exported; an export with an API token counts as the token's user. Absent only "
                    + "if the account no longer exists.", nullable = true) @Nullable AccountViews.UserReference user,
            @Schema(description = "True if the export was made with an API token, as tools and CI pipelines do; "
                    + "false for a browser session.") boolean viaToken,
            @Schema(description = "The name the user gave the API token at the time of the export; absent for a "
                    + "browser session.", example = "CI nightly", nullable = true) @Nullable String tokenName,
            @Schema(description = "The format used per document type of the project's modules, keyed "
                    + "<module>:<type> in key order; \"none\" means only Parison's own data was exported for that "
                    + "type.", example = "{\"acme.quests:log\": \"csv\"}")
            @NotNull @Unmodifiable Map<String, String> formats,
            @Schema(description = "Every format used per document type, keyed <module>:<type> in key order, each "
                    + "list in the order the formats were written; an empty list for Parison's own data only. Left "
                    + "out when no type was written in more than one format, since formats then says everything.",
                    example = "{\"acme.maps:map\": [\"tmx\", \"glazz-world\"]}", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable @Unmodifiable Map<String, List<String>> profile) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code user}, {@code tokenName} or {@code profile} is
         *                              {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ExportEntry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(formats, "formats");
        }
    }

    /**
     * The result of an import.
     *
     * @param id        the id of the new project
     * @param name      the name of the new project
     * @param documents the number of imported documents
     * @param folders   the number of imported folders
     * @param notes     what the import changed or left out
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ImportResult", description = "The project an import created.")
    public record Imported(
            @Schema(description = "The id of the new project.") @NotNull UUID id,
            @Schema(description = "The name of the new project.", example = "Starely") @NotNull String name,
            @Schema(description = "The number of imported documents.", example = "3") int documents,
            @Schema(description = "The number of imported folders, empty ones included.", example = "4") int folders,
            @ArraySchema(arraySchema = @Schema(description = "What the import changed or left out, to show the "
                    + "importer: a name that clashed in its place and got a number added, and folder access it "
                    + "could not carry over, such as a team without a role in the new project. Empty if everything "
                    + "arrived as it was."))
            @NotNull @Unmodifiable List<Note> notes) {

        /**
         * Copies the notes.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Imported {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            notes = List.copyOf(Objects.requireNonNull(notes, "notes"));
        }
    }

    /**
     * Something an import changed or left out, for the importer.
     *
     * <p>The {@link #kind()} says what happened and which other components are set; {@link #text()} says it in
     * English for clients that do not translate:
     *
     * <ul>
     *   <li>{@code numbered}: two entries of the archive had the same name in one place, so the one imported later
     *       got a number; {@code path} is the place ({@code ""} for the top), {@code entry} what it is, {@code name}
     *       the name both had and {@code renamed} the name it got.</li>
     *   <li>{@code restriction-dropped}: the folder at {@code path} was restricted in the exported project, and the
     *       importer may not restrict folders in the new one, so it is open as the project roles allow.</li>
     *   <li>{@code access-left-out}: the folder at {@code path} keeps its restriction, but the {@code teams} and
     *       {@code people} (usernames) it named do not reach the new project and were left out.</li>
     *   <li>{@code paths-unresolved}: the file of the document {@code name} names the {@code paths} the upload does not
     *       have; a file that later comes to such a place in the tree is the one the document shows.</li>
     *   <li>{@code references-left}: the module that knows the references of the document {@code name} failed or is
     *       missing, and the document still names the documents and files {@code paths} by the ids they had in the
     *       archive; references that stand alone in a field were taken along.</li>
     * </ul>
     *
     * @param kind    what happened: {@link #NUMBERED}, {@link #RESTRICTION_DROPPED}, {@link #ACCESS_LEFT_OUT},
     *                {@link #PIN_DROPPED}, {@link #PATHS_UNRESOLVED} or {@link #REFERENCES_LEFT}
     * @param text    the note in English
     * @param path    the folder or place it is about, its names joined by {@code /}; {@code ""} for the top
     * @param entry   for {@code numbered}: {@code folder}, {@code document} or {@code file}; for {@code pin-dropped}
     *                and the kinds after it: {@code document}; otherwise {@code null}
     * @param name    for {@code numbered}: the name the entries shared; for {@code pin-dropped} and
     *                the kinds after it: the document's name; otherwise {@code null}
     * @param renamed for {@code numbered}: the name the later entry got; otherwise {@code null}
     * @param teams   for {@code access-left-out}: the teams left out; otherwise empty
     * @param people  for {@code access-left-out}: the usernames left out; otherwise empty
     * @param paths   for {@code paths-unresolved}: the first paths that found nothing; for {@code references-left}:
     *                the names of the first documents and files still named by their old ids; otherwise empty
     * @param count   for {@code paths-unresolved} and {@code references-left}: how many there are; otherwise
     *                {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ImportNote", description = "Something an import changed or left out. The kind says what and "
            + "which other fields are set; text says it in English.")
    public record Note(
            @Schema(description = "numbered: two entries shared a name in one place and the later one got a number; "
                    + "restriction-dropped: a restricted folder is open, since the importer may not restrict "
                    + "folders; access-left-out: a folder keeps its restriction, but teams or people it named do not "
                    + "reach the new project; pin-dropped: a document showed fixed revisions of files, and now shows "
                    + "them as the archive carries them; paths-unresolved: a file names other files that the upload "
                    + "does not have, listed in paths; references-left: the module that knows a document's "
                    + "references failed or is missing, and inside texts the document still names the documents and "
                    + "files listed in paths by the ids they had in the archive.",
                    allowableValues = {"numbered", "restriction-dropped", "access-left-out", "pin-dropped",
                            "paths-unresolved", "references-left"},
                    example = "numbered") @NotNull String kind,
            @Schema(description = "The note in English.", example = "The archive has two entries named \"Harbor\" in "
                    + "\"Chapters\"; the document imported later is named \"Harbor (2)\".") @NotNull String text,
            @Schema(description = "The folder or place it is about, its names joined by '/'; empty for the top of "
                    + "the project.", example = "Chapters") @NotNull String path,
            @Schema(description = "For numbered: what the renamed entry is; for pin-dropped, paths-unresolved and "
                    + "references-left: document.",
                    nullable = true,
                    allowableValues = {"folder", "document", "file"}, example = "document") @Nullable String entry,
            @Schema(description = "For numbered: the name the entries shared; for pin-dropped, "
                    + "paths-unresolved and references-left: the document's name.",
                    nullable = true, example = "Harbor")
            @Nullable String name,
            @Schema(description = "For numbered: the name the later entry got.", nullable = true,
                    example = "Harbor (2)") @Nullable String renamed,
            @Schema(description = "For access-left-out: the names of the teams left out; empty otherwise.")
            @NotNull @Unmodifiable List<String> teams,
            @Schema(description = "For access-left-out: the usernames of the people left out; empty otherwise.")
            @NotNull @Unmodifiable List<String> people,
            @Schema(description = "For paths-unresolved: each path the document's file names that found nothing, as "
                    + "a place in the project from its top, such as Images/forest.png, or as written where it leaves "
                    + "the project. A file uploaded or moved to such a place later becomes the file the document "
                    + "shows. For references-left: the names of the documents and files the document still names by "
                    + "their old ids. Empty otherwise. At most 100 are listed; count says how many there are.",
                    example = "[\"Images/forest.png\"]")
            @NotNull @Unmodifiable List<String> paths,
            @Schema(description = "For paths-unresolved and references-left: how many there are, of which paths "
                    + "lists the first; null otherwise.", nullable = true, example = "1")
            @Nullable Integer count) {

        /**
         * The kind of a note about a name a number was added to.
         */
        @NotNull
        public static final String NUMBERED = "numbered";

        /**
         * The kind of a note about a document whose pinned file revisions now follow the imported files.
         */
        @NotNull
        public static final String PIN_DROPPED = "pin-dropped";

        /**
         * The kind of a note about a restriction the importer could not carry over.
         */
        @NotNull
        public static final String RESTRICTION_DROPPED = "restriction-dropped";

        /**
         * The kind of a note about teams or people a kept restriction lost.
         */
        @NotNull
        public static final String ACCESS_LEFT_OUT = "access-left-out";

        /**
         * The kind of a note that a document's file names files the upload does not have.
         */
        @NotNull
        public static final String PATHS_UNRESOLVED = "paths-unresolved";

        /**
         * The kind of a note that a document still names documents or files by the ids they had in the archive.
         */
        @NotNull
        public static final String REFERENCES_LEFT = "references-left";

        /**
         * How many names a note lists at most.
         */
        private static final int LISTED = 100;

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Note {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(path, "path");
            teams = List.copyOf(Objects.requireNonNull(teams, "teams"));
            people = List.copyOf(Objects.requireNonNull(people, "people"));
            paths = List.copyOf(Objects.requireNonNull(paths, "paths"));
        }

        /**
         * Notes that an entry got a number because its name was taken in its place.
         *
         * @param path    the place's names joined by {@code /}; {@code ""} for the top
         * @param entry   {@code folder}, {@code document} or {@code file}
         * @param name    the name the entries shared
         * @param renamed the name the later entry got
         * @return the note
         */
        @NotNull
        public static Note numbered(@NotNull final String path,
                                    @NotNull final String entry,
                                    @NotNull final String name,
                                    @NotNull final String renamed) {
            return new Note(NUMBERED, "The archive has two entries named \"" + name + "\" in "
                    + (path.isEmpty() ? "the top of the project" : "\"" + path + "\"") + "; the " + entry
                    + " imported later is named \"" + renamed + "\".", path, entry, name, renamed, List.of(),
                    List.of(), List.of(), null);
        }

        /**
         * Notes that a document pinned revisions of files that the archive does not carry.
         *
         * @param path the place of the document, its folders' names joined by {@code /}; {@code ""} for the top
         * @param name the document's name
         * @return the note
         */
        @NotNull
        public static Note pinDropped(@NotNull final String path, @NotNull final String name) {
            return new Note(PIN_DROPPED, "The document \"" + name + "\" showed fixed revisions of files that the "
                    + "archive does not carry, so it shows those files as the archive has them now.", path,
                    "document", name, null, List.of(), List.of(), List.of(), null);
        }

        /**
         * Notes that a restricted folder is open, since the importer may not restrict folders.
         *
         * @param path the folder's names joined by {@code /}
         * @return the note
         */
        @NotNull
        public static Note restrictionDropped(@NotNull final String path) {
            return new Note(RESTRICTION_DROPPED, "The folder \"" + path + "\" was restricted in the exported "
                    + "project; only an owner or administrator of this project may restrict it, so it is open as the "
                    + "project roles allow.", path, null, null, null, List.of(), List.of(), List.of(), null);
        }

        /**
         * Notes that a folder kept its restriction without some of the teams and people it named.
         *
         * @param path   the folder's names joined by {@code /}
         * @param teams  the teams left out
         * @param people the usernames left out
         * @return the note
         */
        @NotNull
        public static Note accessLeftOut(@NotNull final String path,
                                         @NotNull final List<String> teams,
                                         @NotNull final List<String> people) {
            final List<String> left = new ArrayList<>();
            teams.forEach(team -> left.add("the team \"" + team + "\""));
            people.forEach(person -> left.add("\"" + person + "\""));
            return new Note(ACCESS_LEFT_OUT, "The folder \"" + path + "\" keeps its restriction, but "
                    + String.join(", ", left) + (left.size() == 1 ? " does" : " do") + " not reach this project and "
                    + (left.size() == 1 ? "was" : "were") + " left out; give them a role and name them in the "
                    + "folder's access again. Until then, only those still named and the project's owners and "
                    + "administrators have the restricted access.", path, null, null, null, teams, people,
                    List.of(), null);
        }

        /**
         * Notes that a document still names documents or files by the ids they had in the archive, since the module
         * that knows its references failed or is missing.
         *
         * @param path  the place of the document, its folders' names joined by {@code /}; {@code ""} for the top
         * @param name  the document's name
         * @param names the names of the documents and files it still names; the first 100 are listed
         * @return the note
         */
        @NotNull
        public static Note referencesLeft(@NotNull final String path,
                                          @NotNull final String name,
                                          @NotNull final List<String> names) {
            final List<String> listed = names.subList(0, Math.min(names.size(), LISTED));
            final int more = names.size() - listed.size();
            return new Note(REFERENCES_LEFT, "A module that knows what \"" + name + "\" refers to failed or is "
                    + "missing. References that stand alone were taken along, but some texts in it still name these "
                    + "entries of the exported project by their old ids: " + String.join(", ", listed)
                    + (more > 0 ? " and " + more + " more" : "") + ".", path, "document", name, null, List.of(),
                    List.of(), listed, names.size());
        }

        /**
         * Notes that a document's file names files that the upload does not have.
         *
         * @param path  the place of the document, its folders' names joined by {@code /}; {@code ""} for the top
         * @param name  the document's name
         * @param paths the first paths that found nothing, in the order the format asked for them
         * @param count how many paths found nothing, at least as many as {@code paths} lists
         * @return the note
         */
        @NotNull
        public static Note unresolved(@NotNull final String path,
                                      @NotNull final String name,
                                      @NotNull final List<String> paths,
                                      final int count) {
            final int more = count - paths.size();
            return new Note(PATHS_UNRESOLVED, "The document \"" + name + "\" names " + count
                    + (count == 1 ? " file" : " files") + " that the upload does not have: "
                    + String.join(", ", paths) + (more > 0 ? " and " + more + " more" : "") + ". It keeps the "
                    + (count == 1 ? "path" : "paths") + "; a file uploaded or moved to such a place later is the one "
                    + "it shows.", path, "document", name, null, List.of(), List.of(), paths, count);
        }
    }
}
