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

package de.splatgames.parison.server.content.archive.service.export;

import de.splatgames.parison.module.api.format.AssetInfo;
import de.splatgames.parison.module.api.format.DecodeBudget;
import de.splatgames.parison.module.api.format.DocumentLinks;
import de.splatgames.parison.module.api.format.FormatAssets;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectPaths;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.blob.service.media.MediaInfo;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Where everything lies in an export, as the formats of the export ask for it: the paths of the files and documents the
 * person sees, the places where documents expect a file that does not exist yet, and the facts and bytes of the
 * revisions references name.
 *
 * <p>The places are those of the archive's layout of the formats' shapes, computed before any format writes, so a path
 * a format writes is the path the file or document really has in the archive. Files and documents the person does not
 * see are not in the maps and behave as missing. Each call of a format gets {@link #context(FormatContext, String)}
 * anew; all of them share one budget for the bytes they may read, {@link FormatAssets#MAX_OPEN_BYTES}. Paths are
 * matched by their keys ({@link ProjectPaths#key(String)}), as the tree compares names.
 *
 * <p>Instances belong to one export and its thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportPlaces {

    /**
     * The bytes the formats of the export may still read.
     */
    private long budget;

    /**
     * The memory the formats of the export may fill with what they decode, shared by every document of it.
     */
    @NotNull
    private final DecodeBudget decoding = DecodeBudget.of(DecodeBudget.MAX_BYTES);

    /**
     * The files the person sees, by id.
     */
    @NotNull
    private final Map<UUID, AssetStore.Asset> files;

    /**
     * The archive path of each file the person sees, by id.
     */
    @NotNull
    private final Map<UUID, String> filePaths;

    /**
     * The ids of the files by archive path.
     */
    @NotNull
    private final Map<String, UUID> fileAt;

    /**
     * The archive path where each reserved file is expected, by reserved id.
     */
    @NotNull
    private final Map<UUID, String> pending;

    /**
     * The archive path of each document's first format, by document id.
     */
    @NotNull
    private final Map<String, String> documents;

    /**
     * Reads revisions and their bytes.
     */
    @NotNull
    private final Revisions revisions;

    /**
     * The ids of the documents by the key of their archive path.
     */
    @NotNull
    private final Map<String, String> documentAt;

    /**
     * Creates the places, with the budget of {@link FormatAssets#MAX_OPEN_BYTES}.
     *
     * @param files     the files the person sees, by id
     * @param filePaths their archive paths, by id
     * @param pending   the archive paths where reserved files are expected, by reserved id
     * @param documents the archive path of each document's first format, by document id
     * @param revisions reads revisions and their bytes
     */
    public ExportPlaces(@NotNull final Map<UUID, AssetStore.Asset> files,
                 @NotNull final Map<UUID, String> filePaths,
                 @NotNull final Map<UUID, String> pending,
                 @NotNull final Map<String, String> documents,
                 @NotNull final Revisions revisions) {
        this(files, filePaths, pending, documents, revisions, FormatAssets.MAX_OPEN_BYTES);
    }

    /**
     * Creates the places.
     *
     * @param files     the files the person sees, by id
     * @param filePaths their archive paths, by id
     * @param pending   the archive paths where reserved files are expected, by reserved id
     * @param documents the archive path of each document's first format, by document id
     * @param revisions reads revisions and their bytes
     * @param budget    the most bytes the formats of the export may read together
     */
    ExportPlaces(@NotNull final Map<UUID, AssetStore.Asset> files,
                 @NotNull final Map<UUID, String> filePaths,
                 @NotNull final Map<UUID, String> pending,
                 @NotNull final Map<String, String> documents,
                 @NotNull final Revisions revisions,
                 final long budget) {
        this.files = Map.copyOf(files);
        this.filePaths = Map.copyOf(filePaths);
        this.budget = budget;
        final Map<String, String> documentAt = new HashMap<>();
        documents.forEach((id, path) -> documentAt.put(ProjectPaths.key(path), id));
        this.documentAt = Map.copyOf(documentAt);
        final Map<String, UUID> fileAt = new HashMap<>();
        filePaths.forEach((id, path) -> fileAt.put(ProjectPaths.key(path), id));
        this.fileAt = Map.copyOf(fileAt);
        this.pending = Map.copyOf(pending);
        this.documents = Map.copyOf(documents);
        this.revisions = Objects.requireNonNull(revisions, "revisions");
    }

    /**
     * Returns a format's context with the files and links of the export, from a format's own place.
     *
     * @param base  the context with the contributions, documents and services the format sees
     * @param place the archive path of the format's own place: the folder of a one-file format's file, or the
     *              directory of a directory format
     * @return the context
     */
    @NotNull
    public FormatContext context(@NotNull final FormatContext base, @NotNull final String place) {
        return FormatContext.of(base.extensions(), base.project(), base.services(), new Assets(place),
                new Links(place), this.decoding);
    }

    /**
     * Returns the context export views are mapped in: the base's contributions, documents and services, with the
     * export's files to read and its decode budget.
     *
     * <p>A document's view is mapped once and shared by every format that writes it, each from its own place, so the
     * view's context reads files but answers no path: paths are what a format makes from its own context. Without
     * the files a view that draws images, such as a character's sprite sheet, would come out empty.
     *
     * @param base the context with the contributions, documents and services the view's mapper sees
     * @return the context
     */
    @NotNull
    public FormatContext views(@NotNull final FormatContext base) {
        return FormatContext.of(base.extensions(), base.project(), base.services(), new ViewFiles(),
                DocumentLinks.none(), this.decoding);
    }

    /**
     * Tells whether the export gives formats the place of a reserved file.
     *
     * @param reserved the reserved id
     * @return {@code true} if the place is in the export, {@code false} if it lies below a folder the person does not
     *         see or the id is no reservation of the project
     */
    public boolean reserves(@NotNull final UUID reserved) {
        return this.pending.containsKey(reserved);
    }

    /**
     * Returns the archive path of a format's own place.
     *
     * @param claim  the path the format claimed in the layout
     * @param isFile whether the format writes one file at that path
     * @return the folder of the file, or the directory itself
     */
    @NotNull
    public static String placeOf(@NotNull final String claim, final boolean isFile) {
        return isFile ? ProjectPaths.parent(claim) : claim;
    }

    /**
     * Reads the revisions of files and their bytes for the facts and streams formats ask for.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Revisions {

        /**
         * Finds a revision of a file.
         *
         * @param fileId the file
         * @param number the revision's number
         * @return the revision, or empty if the file has none of that number
         */
        @NotNull
        Optional<AssetStore.Revision> revision(@NotNull final UUID fileId, final int number);

        /**
         * Opens the bytes of a revision.
         *
         * @param revision the revision
         * @return the bytes; the caller closes the stream
         * @throws IOException if the stored bytes cannot be opened
         */
        @NotNull
        InputStream open(@NotNull final AssetStore.Revision revision) throws IOException;
    }

    /**
     * The facts of a revision, as a format sees them.
     *
     * @param name     the file's name
     * @param number   the revision's number
     * @param size     its bytes
     * @param media    its media facts
     * @return the facts
     */
    @NotNull
    private static AssetInfo info(@NotNull final String name,
                                  final int number,
                                  final long size,
                                  @NotNull final MediaInfo media) {
        return new AssetInfo(name, media.mediaType(), size, media.width(), media.height(), media.frames(),
                media.durationMs(), number);
    }

    /**
     * The files of the export, from one format's place, with one budget of bytes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Assets implements FormatAssets {

        /**
         * The archive path of the format's own place.
         */
        @NotNull
        private final String place;

        /**
         * Creates the view.
         *
         * @param place the archive path of the format's own place
         */
        Assets(@NotNull final String place) {
            this.place = place;
        }

        /**
         * Returns the path of a file from the format's own place.
         *
         * @param file the file
         * @return the relative path, or empty
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @NotNull
        @Override
        public Optional<String> relativePath(@NotNull final AssetRef file) {
            return this.path(file, null);
        }

        /**
         * Returns the path of a file from one of the format's files.
         *
         * @param file the file
         * @param from the path in the format's file set
         * @return the relative path, or empty
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public Optional<String> relativePath(@NotNull final AssetRef file, @NotNull final String from) {
            return this.path(file, Objects.requireNonNull(from, "from"));
        }

        /**
         * Returns the facts of the revision a reference names.
         *
         * @param file the file
         * @return the facts, or empty
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @NotNull
        @Override
        public Optional<AssetInfo> info(@NotNull final AssetRef file) {
            final AssetStore.Asset found = ExportPlaces.this.files.get(Objects.requireNonNull(file, "file").asset());
            if (found == null) {
                return Optional.empty();
            }
            final Integer pinned = file.revision();
            if (pinned == null || pinned == found.currentRevision()) {
                return Optional.of(ExportPlaces.info(found.name(), found.currentRevision(), found.size(),
                        found.media()));
            }
            return ExportPlaces.this.revisions.revision(found.id(), pinned).map(revision -> ExportPlaces.info(
                    found.name(), revision.number(), revision.size(), revision.media()));
        }

        /**
         * Opens the bytes of the revision a reference names, within the format's budget.
         *
         * @param file the file
         * @return the bytes, or empty
         * @throws IOException if the stored bytes cannot be opened
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @NotNull
        @Override
        public Optional<InputStream> open(@NotNull final AssetRef file) throws IOException {
            final AssetStore.Asset found = ExportPlaces.this.files.get(Objects.requireNonNull(file, "file").asset());
            if (found == null) {
                return Optional.empty();
            }
            final int number = file.revision() == null ? found.currentRevision() : file.revision();
            final Optional<AssetStore.Revision> revision = ExportPlaces.this.revisions.revision(found.id(), number);
            if (revision.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new Bounded(ExportPlaces.this.revisions.open(revision.get()), ExportPlaces.this));
        }

        /**
         * Finds the file the export holds at a path.
         *
         * @param relative the path
         * @return the file, or empty
         * @throws NullPointerException if {@code relative} is {@code null}
         */
        @NotNull
        @Override
        public Optional<AssetRef> byPath(@NotNull final String relative) {
            return this.find(relative, null);
        }

        /**
         * Finds the file the export holds at a path from one of the format's files.
         *
         * @param relative the path
         * @param from     the path in the format's file set
         * @return the file, or empty
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public Optional<AssetRef> byPath(@NotNull final String relative, @NotNull final String from) {
            return this.find(relative, Objects.requireNonNull(from, "from"));
        }

        /**
         * Returns the relative path of a file or reserved file.
         *
         * @param file the reference
         * @param from the path in the file set, or {@code null} for the own place
         * @return the relative path, or empty
         */
        @NotNull
        private Optional<String> path(@NotNull final AssetRef file, @Nullable final String from) {
            final UUID id = Objects.requireNonNull(file, "file").asset();
            final String target = ExportPlaces.this.filePaths.containsKey(id) ? ExportPlaces.this.filePaths.get(id)
                    : ExportPlaces.this.pending.get(id);
            return Optional.ofNullable(target).map(path -> ProjectPaths.relativize(this.directory(from), path));
        }

        /**
         * Resolves a path to a file the export holds.
         *
         * @param relative the path
         * @param from     the path in the file set, or {@code null} for the own place
         * @return the file, or empty
         */
        @NotNull
        private Optional<AssetRef> find(@NotNull final String relative, @Nullable final String from) {
            return ProjectPaths.resolve(this.directory(from), Objects.requireNonNull(relative, "relative"))
                    .map(ProjectPaths::key).map(ExportPlaces.this.fileAt::get)
                    .map(AssetRef::of);
        }

        /**
         * Returns the directory a path of the file set starts from.
         *
         * @param from the path in the file set, or {@code null} for the own place
         * @return the archive path of the directory
         */
        @NotNull
        private String directory(@Nullable final String from) {
            return ProjectPaths.directory(this.place, from);
        }
    }

    /**
     * Takes bytes from the export's budget.
     *
     * @param bytes the bytes read
     * @throws IOException if the budget is spent
     */
    void spend(final long bytes) throws IOException {
        this.budget -= bytes;
        if (this.budget < 0) {
            throw new IOException("The formats of the export read more than their share of the project's files");
        }
    }

    /**
     * A stream that spends its format's budget as it is read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Bounded extends FilterInputStream {

        /**
         * The export whose budget it spends.
         */
        @NotNull
        private final ExportPlaces owner;

        /**
         * Creates the stream.
         *
         * @param input the bytes
         * @param owner the export whose budget it spends
         */
        Bounded(@NotNull final InputStream input, @NotNull final ExportPlaces owner) {
            super(input);
            this.owner = owner;
        }

        /**
         * Reads one byte.
         *
         * @return the byte, or -1 at the end
         * @throws IOException if reading fails or the budget is spent
         */
        @Override
        public int read() throws IOException {
            final int read = super.read();
            if (read >= 0) {
                this.owner.spend(1);
            }
            return read;
        }

        /**
         * Reads bytes into an array.
         *
         * @param buffer the array
         * @param offset where to start
         * @param length the most bytes to read
         * @return the bytes read, or -1 at the end
         * @throws IOException if reading fails or the budget is spent
         */
        @Override
        public int read(@NotNull final byte[] buffer, final int offset, final int length) throws IOException {
            final int read = super.read(buffer, offset, length);
            if (read > 0) {
                this.owner.spend(read);
            }
            return read;
        }

        /**
         * Skips bytes, which counts as reading them.
         *
         * @param count the most bytes to skip
         * @return the bytes skipped
         * @throws IOException if skipping fails or the budget is spent
         */
        @Override
        public long skip(final long count) throws IOException {
            final long skipped = super.skip(count);
            if (skipped > 0) {
                this.owner.spend(skipped);
            }
            return skipped;
        }
    }

    /**
     * The export's files as a shared export view reads them: their facts and bytes, but no paths, since a view has no
     * place of its own.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class ViewFiles implements FormatAssets {

        /**
         * Reads the files; its place is never asked for.
         */
        @NotNull
        private final Assets files = new Assets("");

        /**
         * Creates the view.
         */
        ViewFiles() {
            // Reads through the export's files.
        }

        /**
         * Answers no path: a view has no place to resolve from.
         *
         * @param file the file
         * @return always empty
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @NotNull
        @Override
        public Optional<String> relativePath(@NotNull final AssetRef file) {
            Objects.requireNonNull(file, "file");
            return Optional.empty();
        }

        /**
         * Answers no path: a view has no place to resolve from.
         *
         * @param file the file
         * @param from the path in a file set
         * @return always empty
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public Optional<String> relativePath(@NotNull final AssetRef file, @NotNull final String from) {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(from, "from");
            return Optional.empty();
        }

        /**
         * Returns the facts of the revision a reference names.
         *
         * @param file the file
         * @return the facts, or empty
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @NotNull
        @Override
        public Optional<AssetInfo> info(@NotNull final AssetRef file) {
            return this.files.info(file);
        }

        /**
         * Opens the bytes of the revision a reference names, within the export's budget.
         *
         * @param file the file
         * @return the bytes, or empty
         * @throws IOException if the stored bytes cannot be opened
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @NotNull
        @Override
        public Optional<InputStream> open(@NotNull final AssetRef file) throws IOException {
            return this.files.open(file);
        }

        /**
         * Finds no file by path: a view has no place to resolve from.
         *
         * @param relative the path
         * @return always empty
         * @throws NullPointerException if {@code relative} is {@code null}
         */
        @NotNull
        @Override
        public Optional<AssetRef> byPath(@NotNull final String relative) {
            Objects.requireNonNull(relative, "relative");
            return Optional.empty();
        }

        /**
         * Finds no file by path: a view has no place to resolve from.
         *
         * @param relative the path
         * @param from     the path in a file set
         * @return always empty
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public Optional<AssetRef> byPath(@NotNull final String relative, @NotNull final String from) {
            Objects.requireNonNull(relative, "relative");
            Objects.requireNonNull(from, "from");
            return Optional.empty();
        }
    }

    /**
     * The documents of the export, from one format's place.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Links implements DocumentLinks {

        /**
         * The archive path of the format's own place.
         */
        @NotNull
        private final String place;

        /**
         * Creates the view.
         *
         * @param place the archive path of the format's own place
         */
        Links(@NotNull final String place) {
            this.place = place;
        }

        /**
         * Returns the path of a document from the format's own place.
         *
         * @param documentId the document's id
         * @return the relative path, or empty
         * @throws NullPointerException if {@code documentId} is {@code null}
         */
        @NotNull
        @Override
        public Optional<String> relativePath(@NotNull final String documentId) {
            return this.path(documentId, null);
        }

        /**
         * Returns the path of a document from one of the format's files.
         *
         * @param documentId the document's id
         * @param from       the path in the format's file set
         * @return the relative path, or empty
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public Optional<String> relativePath(@NotNull final String documentId, @NotNull final String from) {
            return this.path(documentId, Objects.requireNonNull(from, "from"));
        }

        /**
         * Finds the document whose first format lies at a path.
         *
         * @param relative the path
         * @return the document's id, or empty
         * @throws NullPointerException if {@code relative} is {@code null}
         */
        @NotNull
        @Override
        public Optional<String> byPath(@NotNull final String relative) {
            return this.find(relative, null);
        }

        /**
         * Finds the document whose first format lies at a path from one of the format's files.
         *
         * @param relative the path
         * @param from     the path in the format's file set
         * @return the document's id, or empty
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public Optional<String> byPath(@NotNull final String relative, @NotNull final String from) {
            return this.find(relative, Objects.requireNonNull(from, "from"));
        }

        /**
         * Returns the relative path of a document.
         *
         * @param documentId the document's id
         * @param from       the path in the file set, or {@code null} for the own place
         * @return the relative path, or empty
         */
        @NotNull
        private Optional<String> path(@NotNull final String documentId, @Nullable final String from) {
            return Optional.ofNullable(ExportPlaces.this.documents.get(Objects.requireNonNull(documentId,
                    "documentId"))).map(path -> ProjectPaths.relativize(this.directory(from), path));
        }

        /**
         * Resolves a path to a document.
         *
         * @param relative the path
         * @param from     the path in the file set, or {@code null} for the own place
         * @return the document's id, or empty
         */
        @NotNull
        private Optional<String> find(@NotNull final String relative, @Nullable final String from) {
            final Optional<String> resolved = ProjectPaths.resolve(this.directory(from),
                    Objects.requireNonNull(relative, "relative"));
            return resolved.map(ProjectPaths::key).map(ExportPlaces.this.documentAt::get);
        }

        /**
         * Returns the directory a path of the file set starts from.
         *
         * @param from the path in the file set, or {@code null} for the own place
         * @return the archive path of the directory
         */
        @NotNull
        private String directory(@Nullable final String from) {
            return ProjectPaths.directory(this.place, from);
        }
    }
}
