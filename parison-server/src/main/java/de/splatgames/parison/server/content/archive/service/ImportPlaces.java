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

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.AssetInfo;
import de.splatgames.parison.module.api.format.DecodeBudget;
import de.splatgames.parison.module.api.format.DocumentLinks;
import de.splatgames.parison.module.api.format.FormatAssets;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.format.ProjectPaths;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.common.names.ExportPaths;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.blob.service.media.MediaInfo;
import de.splatgames.parison.server.content.blob.service.media.MediaSniffer;
import de.splatgames.parison.server.platform.settings.service.FileLimits;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Where everything lies in an upload of files from elsewhere, as the formats that read it ask for it: the files the
 * import creates, the documents it creates, and the places where a file is named that the upload does not have.
 *
 * <p>Every file and document of the upload has its id before any document is read: a file the id it has in the
 * import's manifest, which becomes the new file's id when the files are created first; a document the id it keeps.
 * A path that names a place in the project where the upload has no file gets a reserved id, the same for every
 * document that names the place, and the import reserves the place for it. Every path that finds no file or document
 * is recorded for the document whose format asked, in the order asked.
 *
 * <p>Paths are those of the upload, which are the places in the new project's tree. Instances belong to one import
 * and its thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ImportPlaces {

    /**
     * The files of the upload, by path.
     */
    @NotNull
    private final Map<String, Upload> files;

    /**
     * The most places one import reserves; paths to further places name nothing.
     */
    static final int MAX_PENDING = 1000;

    /**
     * The ids of the files of the upload by the key of their path.
     */
    @NotNull
    private final Map<String, UUID> fileAt;

    /**
     * The paths of the files of the upload by id.
     */
    @NotNull
    private final Map<UUID, String> filePaths;

    /**
     * The ids of the documents of the upload, by the key of their path.
     */
    @NotNull
    private final Map<String, String> documentAt;

    /**
     * The paths of the documents of the upload, by id.
     */
    @NotNull
    private final Map<String, String> documentPaths;

    /**
     * The reserved ids handed out, by the key of the place they stand for.
     */
    @NotNull
    private final Map<String, UUID> pending = new HashMap<>();

    /**
     * The places of the reserved ids handed out, as first named, by id, in the order handed out.
     */
    @NotNull
    private final Map<UUID, String> pendingPaths = new LinkedHashMap<>();

    /**
     * The bytes the formats of the import may still read, facts included.
     */
    private long budget;

    /**
     * The memory the formats of the import may fill with what they decode, shared by every document of it.
     */
    @NotNull
    private final DecodeBudget decoding = DecodeBudget.of(DecodeBudget.MAX_BYTES);

    /**
     * The limits an image is held to when its facts are read.
     */
    @NotNull
    private final FileLimits limits;

    /**
     * The facts of the files read so far, by id.
     */
    @NotNull
    private final Map<UUID, MediaInfo> facts = new HashMap<>();

    /**
     * Creates the places, with the budget of {@link FormatAssets#MAX_OPEN_BYTES}.
     *
     * @param files      the files of the upload with their ids, by path
     * @param documentAt the ids of the documents of the upload, by path
     * @param limits     the limits an image is held to when its facts are read
     */
    ImportPlaces(@NotNull final Map<String, Upload> files,
                 @NotNull final Map<String, String> documentAt,
                 @NotNull final FileLimits limits) {
        this(files, documentAt, limits, FormatAssets.MAX_OPEN_BYTES);
    }

    /**
     * Creates the places.
     *
     * <p>Paths are matched by their keys ({@link ProjectPaths#key(String)}), as the tree compares names, so a file
     * named {@code Tiles/grass.png} answers a path {@code tiles/Grass.png}.
     *
     * @param files      the files of the upload with their ids, by path
     * @param documentAt the ids of the documents of the upload, by path
     * @param limits     the limits an image is held to when its facts are read
     * @param budget     the most bytes the formats of the import may read together
     */
    ImportPlaces(@NotNull final Map<String, Upload> files,
                 @NotNull final Map<String, String> documentAt,
                 @NotNull final FileLimits limits,
                 final long budget) {
        this.files = Map.copyOf(files);
        final Map<String, UUID> fileAt = new HashMap<>();
        final Map<UUID, String> filePaths = new HashMap<>();
        files.forEach((path, file) -> {
            fileAt.put(ProjectPaths.key(path), file.id());
            filePaths.put(file.id(), path);
        });
        this.fileAt = Map.copyOf(fileAt);
        this.filePaths = Map.copyOf(filePaths);
        final Map<String, String> documentKeys = new HashMap<>();
        final Map<String, String> documentPaths = new HashMap<>();
        documentAt.forEach((path, id) -> {
            documentKeys.put(ProjectPaths.key(path), id);
            documentPaths.put(id, path);
        });
        this.documentAt = Map.copyOf(documentKeys);
        this.documentPaths = Map.copyOf(documentPaths);
        this.limits = Objects.requireNonNull(limits, "limits");
        this.budget = budget;
    }

    /**
     * Returns a format's context with the files and documents of the upload, from a format's own place.
     *
     * @param project    the documents the context shows
     * @param place      the path of the format's own place in the upload
     * @param unresolved receives every path that finds nothing
     * @param named      receives the path of every file of the upload a path finds
     * @return the context
     */
    @NotNull
    FormatContext context(@NotNull final ProjectDocuments project,
                          @NotNull final String place,
                          @NotNull final Set<String> unresolved,
                          @NotNull final Set<String> named) {
        return FormatContext.of(Extensions.none(), project, Services.none(), new Assets(place, unresolved, named),
                new Links(place, unresolved), this.decoding);
    }

    /**
     * Returns the reserved ids handed out.
     *
     * @return the id of each place a document named where the upload has no file, by the place's path
     */
    @NotNull
    @Unmodifiable
    Map<String, UUID> pending() {
        final Map<String, UUID> byPath = new LinkedHashMap<>();
        this.pendingPaths.forEach((id, path) -> byPath.put(path, id));
        return Collections.unmodifiableMap(byPath);
    }

    /**
     * Takes bytes from the import's budget.
     *
     * @param bytes the bytes read
     * @throws IOException if the budget is spent
     */
    void spend(final long bytes) throws IOException {
        this.budget -= bytes;
        if (this.budget < 0) {
            throw new IOException("The formats of the import read more than their share of the upload's files");
        }
    }

    /**
     * A file of the upload.
     *
     * @param id      the id the import's manifest gives it
     * @param name    its name
     * @param content its bytes, unpacked
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Upload(@NotNull UUID id, @NotNull String name, @NotNull TemporaryFile content) {
    }

    /**
     * Returns the directory a path of a format's file set starts from.
     *
     * @param place the format's own place
     * @param from  the path in the file set, or {@code null} for the own place
     * @return the path of the directory in the upload
     */
    @NotNull
    private static String directory(@NotNull final String place, @Nullable final String from) {
        return ProjectPaths.directory(place, from);
    }

    /**
     * Tells whether a path can be a place in the tree: every name in it is a valid name of the tree, and the place
     * keeps the depth and length a new project allows, so a file could later be uploaded there.
     *
     * @param path the path
     * @return {@code true} if a file could lie there
     */
    static boolean isPlace(@NotNull final String path) {
        final List<String> names = List.of(path.split("/", -1));
        for (final String name : names) {
            if (EntryNames.problem(name) != null) {
                return false;
            }
        }
        return ExportPaths.check(names, false) == null;
    }

    /**
     * The files of the upload, from one format's place.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Assets implements FormatAssets {

        /**
         * The path of the format's own place.
         */
        @NotNull
        private final String place;

        /**
         * Receives every path that finds no file.
         */
        @NotNull
        private final Set<String> unresolved;

        /**
         * Receives the path of every file of the upload a path finds.
         */
        @NotNull
        private final Set<String> named;

        /**
         * Creates the view.
         *
         * @param place      the path of the format's own place
         * @param unresolved receives every path that finds no file
         * @param named      receives the path of every file of the upload a path finds
         */
        Assets(@NotNull final String place, @NotNull final Set<String> unresolved, @NotNull final Set<String> named) {
            this.place = place;
            this.unresolved = unresolved;
            this.named = named;
        }

        /**
         * Returns the path of a file or reserved file from the format's own place.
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
         * Returns the path of a file or reserved file from one of the format's files.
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
         * Returns the facts of a file of the upload, which has one revision.
         *
         * @param file the file
         * @return the facts, or empty for a file the upload does not have or a revision other than 1
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @NotNull
        @Override
        public Optional<AssetInfo> info(@NotNull final AssetRef file) {
            final Upload found = this.upload(file);
            if (found == null) {
                return Optional.empty();
            }
            final MediaInfo media = ImportPlaces.this.facts.computeIfAbsent(found.id(), id -> this.sniff(found));
            return Optional.of(new AssetInfo(found.name(), media.mediaType(), found.content().size(), media.width(),
                    media.height(), media.frames(), media.durationMs(), 1));
        }

        /**
         * Opens the bytes of a file of the upload, within the format's budget.
         *
         * @param file the file
         * @return the bytes, or empty under the conditions of {@link #info(AssetRef)}
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @NotNull
        @Override
        public Optional<InputStream> open(@NotNull final AssetRef file) {
            final Upload found = this.upload(file);
            return found == null ? Optional.empty()
                    : Optional.of(new Spending(found.content().open(), ImportPlaces.this));
        }

        /**
         * Finds the file of the upload at a path, or reserves the place.
         *
         * @param relative the path
         * @return the file or a reserved file, or empty if the path names no place of the project
         * @throws NullPointerException if {@code relative} is {@code null}
         */
        @NotNull
        @Override
        public Optional<AssetRef> byPath(@NotNull final String relative) {
            return this.find(relative, null);
        }

        /**
         * Finds the file of the upload at a path from one of the format's files, or reserves the place.
         *
         * @param relative the path
         * @param from     the path in the format's file set
         * @return the file or a reserved file, or empty if the path names no place of the project
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public Optional<AssetRef> byPath(@NotNull final String relative, @NotNull final String from) {
            return this.find(relative, Objects.requireNonNull(from, "from"));
        }

        /**
         * Returns the upload's file a reference names in its one revision.
         *
         * @param file the reference
         * @return the file, or {@code null}
         */
        @Nullable
        private Upload upload(@NotNull final AssetRef file) {
            final String path = ImportPlaces.this.filePaths.get(Objects.requireNonNull(file, "file").asset());
            final Integer pinned = file.revision();
            if (path == null || (pinned != null && pinned != 1)) {
                return null;
            }
            return ImportPlaces.this.files.get(path);
        }

        /**
         * Reads the facts of a file of the upload as the store will find them.
         *
         * @param file the file
         * @return its facts; a plain file's for content the store keeps as a plain file
         */
        @NotNull
        private MediaInfo sniff(@NotNull final Upload file) {
            try {
                // The sniffer's reads count against the import's budget like a format's.
                return MediaSniffer.sniff(() -> new Spending(file.content().open(), ImportPlaces.this),
                        file.content().size(), ImportPlaces.this.limits);
            } catch (final ApiException | IOException refused) {
                return MediaInfo.UNKNOWN;
            }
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
            final String kept = ImportPlaces.this.filePaths.get(id);
            final String target = kept != null ? kept : ImportPlaces.this.pendingPaths.get(id);
            return Optional.ofNullable(target).map(path -> ProjectPaths.relativize(directory(this.place, from),
                    path));
        }

        /**
         * Resolves a path to a file of the upload or a reserved file, recording a path that finds no file.
         *
         * @param relative the path
         * @param from     the path in the file set, or {@code null} for the own place
         * @return the reference, or empty if the path names no place of the project
         */
        @NotNull
        private Optional<AssetRef> find(@NotNull final String relative, @Nullable final String from) {
            Objects.requireNonNull(relative, "relative");
            final Optional<String> resolved = ProjectPaths.resolve(directory(this.place, from), relative);
            if (resolved.isEmpty()) {
                this.unresolved.add(relative);
                return Optional.empty();
            }
            final String key = ProjectPaths.key(resolved.get());
            final UUID found = ImportPlaces.this.fileAt.get(key);
            if (found != null) {
                this.named.add(ImportPlaces.this.filePaths.get(found));
                return Optional.of(AssetRef.of(found));
            }
            this.unresolved.add(resolved.get());
            final UUID reserved = ImportPlaces.this.pending.get(key);
            if (reserved != null) {
                return Optional.of(AssetRef.of(reserved));
            }
            if (!isPlace(resolved.get()) || ImportPlaces.this.pending.size() >= MAX_PENDING) {
                return Optional.empty();
            }
            final UUID id = UUID.randomUUID();
            ImportPlaces.this.pending.put(key, id);
            ImportPlaces.this.pendingPaths.put(id, resolved.get());
            return Optional.of(AssetRef.of(id));
        }
    }

    /**
     * A stream that spends its format's budget as it is read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Spending extends FilterInputStream {

        /**
         * The import whose budget it spends.
         */
        @NotNull
        private final ImportPlaces owner;

        /**
         * Creates the stream.
         *
         * @param input the bytes
         * @param owner the import whose budget it spends
         */
        Spending(@NotNull final InputStream input, @NotNull final ImportPlaces owner) {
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
     * The documents of the upload, from one format's place.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Links implements DocumentLinks {

        /**
         * The path of the format's own place.
         */
        @NotNull
        private final String place;

        /**
         * Receives every path that finds no document.
         */
        @NotNull
        private final Set<String> unresolved;

        /**
         * Creates the view.
         *
         * @param place      the path of the format's own place
         * @param unresolved receives every path that finds no document
         */
        Links(@NotNull final String place, @NotNull final Set<String> unresolved) {
            this.place = place;
            this.unresolved = unresolved;
        }

        /**
         * Returns the path of a document of the upload from the format's own place.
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
         * Returns the path of a document of the upload from one of the format's files.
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
         * Finds the document the upload has at a path.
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
         * Finds the document the upload has at a path from one of the format's files.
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
         * Returns the relative path of a document of the upload.
         *
         * @param documentId the document's id
         * @param from       the path in the file set, or {@code null} for the own place
         * @return the relative path, or empty
         */
        @NotNull
        private Optional<String> path(@NotNull final String documentId, @Nullable final String from) {
            Objects.requireNonNull(documentId, "documentId");
            return Optional.ofNullable(ImportPlaces.this.documentPaths.get(documentId))
                    .map(path -> ProjectPaths.relativize(directory(this.place, from), path));
        }

        /**
         * Resolves a path to a document of the upload, recording a path that finds none.
         *
         * @param relative the path
         * @param from     the path in the file set, or {@code null} for the own place
         * @return the document's id, or empty
         */
        @NotNull
        private Optional<String> find(@NotNull final String relative, @Nullable final String from) {
            final Optional<String> resolved = ProjectPaths.resolve(directory(this.place, from),
                    Objects.requireNonNull(relative, "relative"));
            final String found = resolved.map(ProjectPaths::key).map(ImportPlaces.this.documentAt::get).orElse(null);
            if (found == null) {
                this.unresolved.add(resolved.orElse(relative));
            }
            return Optional.ofNullable(found);
        }
    }
}
