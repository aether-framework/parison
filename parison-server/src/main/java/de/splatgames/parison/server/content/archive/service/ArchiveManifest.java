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

package de.splatgames.parison.server.content.archive.service;

import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The file {@code project.json} of a project archive: what the archive holds and where.
 *
 * <p>Its JSON form is the record encoded by its derived codec, one field per component in declaration order. It has
 * no timestamp, and its folders and documents are ordered by id, which is the order they were created in, so the same
 * project always gives the same archive, and a rename or a move changes the lines of what was renamed or moved (and
 * the paths below a renamed or moved folder), never the order of the others.
 *
 * <p>Archives of an older format version are brought to {@value #FORMAT_VERSION} through Aether Datafixers before
 * they are decoded, with the schemas and fixes of {@link ArchiveManifestData} under {@link #TYPE}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param formatVersion      the version of the archive format; {@value #FORMAT_VERSION} for this release
 * @param parisonVersion     the version of the module API of the server that wrote the archive
 * @param projectName        the name of the project
 * @param projectDescription the description of the project, empty if it has none; an empty description is left out
 *                           of the file, and a file without the field reads as empty
 * @param pathLimitsLifted   whether the project had lifted its limits on exported paths, so an import lifts them too
 * @param modules            the modules the project uses, in the order they were enabled
 * @param folders            the folders the exporting person saw, ordered by id
 * @param documents          the documents the exporting person saw, ordered by id
 * @param files              the files the exporting person saw, ordered by id; an archive without the field has none
 * @param pending            the places where documents of the archive expect a file that did not exist yet, ordered
 *                           by id; an archive without the field has none
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ArchiveService
 */
public record ArchiveManifest(int formatVersion,
                              @NotNull String parisonVersion,
                              @NotNull String projectName,
                              @NotNull Optional<String> projectDescription,
                              boolean pathLimitsLifted,
                              @NotNull @Unmodifiable List<Module> modules,
                              @NotNull @Unmodifiable List<Folder> folders,
                              @NotNull @Unmodifiable List<Document> documents,
                              @NotNull @Unmodifiable List<File> files,
                              @NotNull @Unmodifiable List<Pending> pending) {

    /**
     * The archive format version this release writes and the highest it reads.
     */
    public static final int FORMAT_VERSION = 3;

    /**
     * The directory of Parison's own data that holds the earlier revisions of files that documents pin, as
     * {@code .parison/files/<file id>/<revision>}.
     */
    public static final String REVISIONS = ".parison/files";

    /**
     * The path of the manifest in the archive.
     */
    public static final String PATH = "project.json";

    /**
     * The directory of Parison's own data in the archive.
     */
    public static final String DATA = ".parison";

    /**
     * The type reference the manifest is migrated under.
     */
    public static final TypeReference TYPE = new TypeReference("parison:archive-manifest");

    /**
     * The codec of the JSON form, derived from the record.
     */
    public static final Codec<ArchiveManifest> CODEC = RecordCodecs.derive(ArchiveManifest.class);

    /**
     * Copies the lists.
     *
     * @throws NullPointerException if a component is {@code null} or a list contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ArchiveManifest {
        Objects.requireNonNull(parisonVersion, "parisonVersion");
        Objects.requireNonNull(projectName, "projectName");
        Objects.requireNonNull(projectDescription, "projectDescription");
        modules = List.copyOf(Objects.requireNonNull(modules, "modules"));
        folders = List.copyOf(Objects.requireNonNull(folders, "folders"));
        documents = List.copyOf(Objects.requireNonNull(documents, "documents"));
        files = List.copyOf(Objects.requireNonNull(files, "files"));
        pending = List.copyOf(Objects.requireNonNull(pending, "pending"));
    }

    /**
     * A module the project uses.
     *
     * @param id      the module id
     * @param version the version of the module that wrote the archive
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Module(@NotNull String id, @NotNull String version) {
    }

    /**
     * A folder of the project's tree.
     *
     * <p>An import reads its id, parent and name; the path says where the folder is in the archive, for tools and
     * people, and is not read back.
     *
     * @param id     the folder id on the exporting server
     * @param parent the id of the folder it sits in, empty at the top of the project
     * @param name   the folder name as people typed it
     * @param path   the archive path of its directory: its escaped name below its parent's path; a folder that holds
     *               nothing in the archive is written as an empty directory entry {@code <path>/}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Folder(@NotNull String id,
                         @NotNull Optional<String> parent,
                         @NotNull String name,
                         @NotNull String path) {

        /**
         * Returns the archive path of Parison's own data about the folder: who may see and change it.
         *
         * <p>The file exists only for a folder that restricts who sees or changes it, and only in an archive exported
         * by one of the project's owners or administrators.
         *
         * @return {@code .parison/folders/<id>.json}
         */
        @NotNull
        public String accessPath() {
            return DATA + "/folders/" + this.id + ".json";
        }
    }

    /**
     * A document in the archive.
     *
     * @param id          the document id on the exporting server
     * @param module      the module that owns the document type
     * @param type        the document type name
     * @param name        the document name
     * @param folder      the id of the folder it sits in, empty at the top of the project
     * @param dataVersion the data version of the content in {@code .parison/}
     * @param format      the export format of the files, the first one if the document went out in several; empty if
     *                    only Parison's data was exported
     * @param files       the archive paths of the format files, format after format, each in the order the format
     *                    wrote them
     * @param formats     each format with its files, in the order they were written; present only if the document
     *                    went out in more than one format, since {@code format} and {@code files} say everything
     *                    otherwise
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Document(@NotNull String id,
                           @NotNull String module,
                           @NotNull String type,
                           @NotNull String name,
                           @NotNull Optional<String> folder,
                           int dataVersion,
                           @NotNull Optional<String> format,
                           @NotNull @Unmodifiable List<String> files,
                           @NotNull Optional<List<FormatFiles>> formats) {

        /**
         * Describes a document written in at most one format.
         *
         * @param id          the document id on the exporting server
         * @param module      the module that owns the document type
         * @param type        the document type name
         * @param name        the document name
         * @param folder      the id of the folder it sits in, empty at the top of the project
         * @param dataVersion the data version of the content in {@code .parison/}
         * @param format      the export format of the files, empty if only Parison's data was exported
         * @param files       the archive paths of the format files, in the order the format wrote them
         */
        public Document(@NotNull final String id,
                        @NotNull final String module,
                        @NotNull final String type,
                        @NotNull final String name,
                        @NotNull final Optional<String> folder,
                        final int dataVersion,
                        @NotNull final Optional<String> format,
                        @NotNull final List<String> files) {
            this(id, module, type, name, folder, dataVersion, format, files, Optional.empty());
        }

        /**
         * Returns the archive path of Parison's own data of the document.
         *
         * @return {@code .parison/documents/<id>.json}
         */
        @NotNull
        public String dataPath() {
            return DATA + "/documents/" + this.id + ".json";
        }
    }

    /**
     * One of several formats a document went out in, with the files it wrote.
     *
     * @param name  the format's name
     * @param files the archive paths of its files, in the order it wrote them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record FormatFiles(@NotNull String name, @NotNull @Unmodifiable List<String> files) {
    }

    /**
     * A file of the project, as {@code project.json} lists it; the bytes of its current revision are the archive entry
     * at {@code path}, its place in the tree, so files that name it by a relative path find it there.
     *
     * @param id        the file's id in the exporting project
     * @param name      its name with its extension
     * @param folder    the id of its folder, empty at the top
     * @param path      its path in the archive
     * @param sha256    the SHA-256 of the current revision's bytes in lower-case hex, which an import checks; empty in
     *                  archives written before files carried it
     * @param mediaType the media type the server found in the bytes; empty in archives written before files carried it
     * @param revision  the number of the current revision in the exporting project, which pinned references of the
     *                  archive's documents are compared with; empty in archives written before files carried it
     * @param revisions the earlier revisions the archive's documents pin, by number; empty if they pin none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record File(@NotNull String id,
                       @NotNull String name,
                       @NotNull Optional<String> folder,
                       @NotNull String path,
                       @NotNull Optional<String> sha256,
                       @NotNull Optional<String> mediaType,
                       @NotNull Optional<Integer> revision,
                       @NotNull Optional<List<Revision>> revisions) {

        /**
         * Creates the entry of a file as an archive without hashes and revisions lists it.
         *
         * @param id     the file's id
         * @param name   its name
         * @param folder its folder's id, empty at the top
         * @param path   its path in the archive
         */
        public File(@NotNull final String id,
                    @NotNull final String name,
                    @NotNull final Optional<String> folder,
                    @NotNull final String path) {
            this(id, name, folder, path, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        }

        /**
         * Returns the archive path of an earlier revision of a file.
         *
         * @param id     the file's id in the exporting project
         * @param number the revision's number
         * @return {@code .parison/files/<id>/<number>}
         */
        @NotNull
        public static String revisionPath(@NotNull final String id, final int number) {
            return REVISIONS + "/" + id + "/" + number;
        }
    }

    /**
     * An earlier revision of a file that a document of the archive pins; its bytes are the archive entry at
     * {@link File#revisionPath(String, int)}.
     *
     * @param number the revision's number in the exporting project
     * @param sha256 the SHA-256 of its bytes in lower-case hex
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Revision(int number, @NotNull String sha256) {
    }

    /**
     * A place where documents of the archive expect a file that did not exist yet: the reserved id their references
     * hold and the place in the tree.
     *
     * @param id   the reserved id
     * @param path the names of the place's folders and of the file, joined by {@code /}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Pending(@NotNull String id, @NotNull String path) {
    }

    /**
     * Who may see and who may change a restricted folder: the content of {@code .parison/folders/<id>.json}.
     *
     * <p>People are named by username and teams by name, since ids do not carry over to another server. A present side
     * restricts; a present side that names nobody leaves the folder to the project's owners and administrators.
     *
     * @param view   who may see the folder and everything below it, empty if it is open to every member
     * @param change who may change it, empty if the project role decides
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Access(@NotNull Optional<Side> view, @NotNull Optional<Side> change) {

        /**
         * The codec of the JSON form, derived from the record.
         */
        public static final Codec<Access> CODEC = RecordCodecs.derive(Access.class);
    }

    /**
     * The teams and people one side of a restricted folder admits.
     *
     * @param teams  the team names, sorted
     * @param people the usernames, sorted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Side(@NotNull @Unmodifiable List<String> teams, @NotNull @Unmodifiable List<String> people) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a list or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Side {
            teams = List.copyOf(Objects.requireNonNull(teams, "teams"));
            people = List.copyOf(Objects.requireNonNull(people, "people"));
        }
    }
}
