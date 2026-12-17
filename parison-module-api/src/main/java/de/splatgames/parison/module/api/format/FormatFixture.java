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

package de.splatgames.parison.module.api.format;

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.service.Services;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Fake files and documents at fake paths, for the tests of a format that writes or reads paths between files.
 *
 * <p>A fixture stands for a project as an export or an import shows it to one format: the format's own place, the
 * files with their paths, facts and bytes, and the other documents with their paths. Its {@link #context()} answers
 * {@link FormatContext#assets()} and {@link FormatContext#documents()} the way the server does, so a test checks the
 * paths a format writes and the references it reads without a server:
 * {@snippet lang=java id=formatFixture :
 * final AssetRef image = AssetRef.of(UUID.fromString("019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f"));
 * final FormatFixture fixture = FormatFixture.in("Tilesets")
 *         .file(image, "Images/forest.png", AssetInfo.image("forest.png", "image/png", 1024, 256, 128))
 *         .build();
 * final FileSet files = tester.export(TilesetModule.TILESET, "tsx", tileset, fixture.context());
 * final Tileset read = tester.importFile(TilesetModule.TILESET, "Tilesets/forest.tsx",
 *         Objects.requireNonNull(files.bytes("tileset.tsx")), fixture.context());
 * }
 *
 * <h2>Behavior</h2>
 * <ul>
 *   <li>A file or document the fixture does not hold behaves as missing, as a hidden one does on the server.</li>
 *   <li>Paths are compared as the server compares them: {@code from} must be a path a {@link FileSet} allows, and
 *       two paths that differ only in letter case or Unicode normalization name the same place
 *       ({@link ProjectPaths#key(String)}).</li>
 *   <li>{@link FormatAssets#byPath(String)} behaves as during an import: a path to a place the tree allows by
 *       default where the fixture holds no file answers with a pending reference, whose id is derived from the
 *       place, and whose {@link FormatAssets#relativePath(AssetRef)} is the path where the file is expected. Every
 *       path that finds no file or document is listed in {@link #unresolved()}.</li>
 *   <li>The fixture holds one revision per file, numbered as its {@link AssetInfo} says; the files of an import have
 *       revision 1, the default of {@link AssetInfo#image}. A reference pinned to another revision finds the file's
 *       path, as on the server, but no facts and no bytes.</li>
 *   <li>All streams of a fixture together read at most {@link FormatAssets#MAX_OPEN_BYTES} bytes, as all formats of
 *       one export or import on the server do.</li>
 *   <li>Every context of a fixture shares one {@link DecodeBudget} of {@value DecodeBudget#MAX_BYTES} bytes, as the
 *       documents of one import or export on the server do.</li>
 * </ul>
 *
 * <p>A fixture is for tests and is thread-safe; its builder is confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FormatContext#of(Extensions, ProjectDocuments, Services, FormatAssets, DocumentLinks)
 */
public final class FormatFixture {

    /**
     * The format's own place.
     */
    @NotNull
    private final String place;

    /**
     * The files by id.
     */
    @NotNull
    @Unmodifiable
    private final Map<UUID, Held> files;

    /**
     * The ids of the files by path.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, UUID> filePaths;

    /**
     * The paths of the documents by id.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, String> documents;

    /**
     * The ids of the documents by path.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, String> documentPaths;

    /**
     * The places of the pending references handed out, by id.
     */
    @NotNull
    private final Map<UUID, String> pending = Collections.synchronizedMap(new LinkedHashMap<>());

    /**
     * The most folders a place lies below, as a project allows by default.
     */
    private static final int MAX_DEPTH = 12;

    /**
     * The most characters of a place's path, as a project allows by default.
     */
    private static final int MAX_PATH = 200;

    /**
     * The most characters of one name of the tree.
     */
    private static final int MAX_NAME = 100;

    /**
     * The bytes the fixture's streams have read.
     */
    @NotNull
    private final AtomicLong spent = new AtomicLong();

    /**
     * The decode budget every context of the fixture shares, as the documents of one import do.
     */
    @NotNull
    private final DecodeBudget decoding = DecodeBudget.of(DecodeBudget.MAX_BYTES);

    /**
     * The paths that found nothing, in order.
     */
    @NotNull
    private final Set<String> unresolved = Collections.synchronizedSet(new TreeSet<>());

    /**
     * Creates the fixture from its builder.
     *
     * @param builder the builder
     */
    private FormatFixture(@NotNull final Builder builder) {
        this.place = builder.place;
        this.files = Map.copyOf(builder.files);
        final Map<String, UUID> filePaths = new LinkedHashMap<>();
        builder.files.forEach((id, held) -> filePaths.put(ProjectPaths.key(held.path()), id));
        this.filePaths = Map.copyOf(filePaths);
        this.documents = Map.copyOf(builder.documents);
        final Map<String, String> documentPaths = new LinkedHashMap<>();
        builder.documents.forEach((id, path) -> documentPaths.put(ProjectPaths.key(path), id));
        this.documentPaths = Map.copyOf(documentPaths);
    }

    /**
     * Starts a fixture whose format has its own place in a folder.
     *
     * @param place the project path of the format's own place: the folder that holds a one-file format's file, or the
     *              directory a directory format writes; empty for the top
     * @return the builder
     * @throws NullPointerException if {@code place} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder in(@NotNull final String place) {
        return new Builder(Objects.requireNonNull(place, "place"));
    }

    /**
     * Returns a context with the fixture's files and links and nothing else.
     *
     * @return the context; its extensions, documents and services are empty
     */
    @NotNull
    @Contract("-> new")
    public FormatContext context() {
        return this.context(ProjectDocuments.none());
    }

    /**
     * Returns a context with the fixture's files and links and the given documents, for testing
     * {@link DocumentFormat#link(Object, FormatContext)}.
     *
     * @param project the documents the context shows
     * @return the context; its extensions and services are empty
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public FormatContext context(@NotNull final ProjectDocuments project) {
        return FormatContext.of(Extensions.none(), project, Services.none(), new Assets(), new Links(),
                this.decoding);
    }

    /**
     * Returns the paths that found no file or document so far.
     *
     * @return the project paths where nothing lies, and the text as written for paths that leave the project, sorted
     */
    @NotNull
    @Unmodifiable
    public List<String> unresolved() {
        synchronized (this.unresolved) {
            return List.copyOf(this.unresolved);
        }
    }

    /**
     * Returns the directory a path of the format's file set starts from.
     *
     * @param from the path in the file set, or {@code null} for the format's own place
     * @return the project path of the directory
     */
    @NotNull
    private String directory(@Nullable final String from) {
        return ProjectPaths.directory(this.place, from);
    }

    /**
     * Tells whether a project path can be a place of the tree under a project's default rules: every name is not
     * blank, has at most 100 characters, neither starts nor ends with white space, holds no control character and
     * is not made of dots only; the place lies at most 12 folders deep and the path has at most 200 characters.
     *
     * @param path the project path
     * @return {@code true} if a file could be put there
     */
    private static boolean isPlace(@NotNull final String path) {
        final String[] names = path.split("/", -1);
        if (names.length - 1 > MAX_DEPTH || path.length() > MAX_PATH) {
            return false;
        }
        for (final String name : names) {
            if (name.isBlank() || name.length() > MAX_NAME || Character.isWhitespace(name.charAt(0))
                    || Character.isWhitespace(name.charAt(name.length() - 1))
                    || name.chars().anyMatch(Character::isISOControl)
                    || name.chars().allMatch(character -> character == '.')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Takes bytes from the fixture's budget.
     *
     * @param bytes the bytes read
     * @throws IOException if the budget is spent
     */
    private void spend(final long bytes) throws IOException {
        if (this.spent.addAndGet(bytes) > FormatAssets.MAX_OPEN_BYTES) {
            throw new IOException("The format read more than " + FormatAssets.MAX_OPEN_BYTES + " bytes of the "
                    + "project's files");
        }
    }

    /**
     * A file of the fixture.
     *
     * @param path  its project path
     * @param info  its facts
     * @param bytes its bytes, read only and never handed out
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Held(@NotNull String path, @NotNull AssetInfo info, @NotNull ByteBuffer bytes) {

        /**
         * Returns a stream over a copy of the bytes.
         *
         * @return the stream
         */
        @NotNull
        InputStream stream() {
            final ByteBuffer copy = this.bytes.duplicate();
            final byte[] content = new byte[copy.remaining()];
            copy.get(content);
            return new ByteArrayInputStream(content);
        }
    }

    /**
     * Collects the files and documents of a {@link FormatFixture}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * The format's own place.
         */
        @NotNull
        private final String place;

        /**
         * The files by id, in the order added.
         */
        @NotNull
        private final Map<UUID, Held> files = new LinkedHashMap<>();

        /**
         * The documents' paths by id, in the order added.
         */
        @NotNull
        private final Map<String, String> documents = new LinkedHashMap<>();

        /**
         * Creates the builder.
         *
         * @param place the format's own place
         */
        private Builder(@NotNull final String place) {
            this.place = place;
        }

        /**
         * Adds a file with its facts and no bytes.
         *
         * @param file the reference that names it; a pinned reference adds the file with its id
         * @param path its project path, such as {@code Images/forest.png}
         * @param info its facts
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _, _ -> this")
        public Builder file(@NotNull final AssetRef file, @NotNull final String path, @NotNull final AssetInfo info) {
            return this.file(file, path, info, new byte[0]);
        }

        /**
         * Adds a file with its facts and bytes.
         *
         * @param file  the reference that names it
         * @param path  its project path
         * @param info  its facts
         * @param bytes its bytes, which {@link FormatAssets#open(AssetRef)} streams; copied
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _, _, _ -> this")
        public Builder file(@NotNull final AssetRef file,
                            @NotNull final String path,
                            @NotNull final AssetInfo info,
                            @NotNull final byte[] bytes) {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(info, "info");
            Objects.requireNonNull(bytes, "bytes");
            this.files.put(file.asset(), new Held(path, info, ByteBuffer.wrap(bytes.clone()).asReadOnlyBuffer()));
            return this;
        }

        /**
         * Adds a document.
         *
         * @param id   the document's id
         * @param path the project path of its file, or of its directory for a directory format
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder document(@NotNull final String id, @NotNull final String path) {
            this.documents.put(Objects.requireNonNull(id, "id"), Objects.requireNonNull(path, "path"));
            return this;
        }

        /**
         * Builds the fixture.
         *
         * @return the fixture with the files and documents added so far
         */
        @NotNull
        @CheckReturnValue
        public FormatFixture build() {
            return new FormatFixture(this);
        }
    }

    /**
     * The files of the fixture as a format sees them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Assets implements FormatAssets {

        /**
         * Creates the view.
         */
        Assets() {
        }

        /**
         * Returns the path of a file or pending reference from the format's own place.
         *
         * @param file the file
         * @return the relative path, or empty if the fixture does not hold it
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @NotNull
        @Override
        public Optional<String> relativePath(@NotNull final AssetRef file) {
            return this.path(file, null);
        }

        /**
         * Returns the path of a file or pending reference from one of the format's files.
         *
         * @param file the file
         * @param from the path in the format's file set
         * @return the relative path, or empty if the fixture does not hold it
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public Optional<String> relativePath(@NotNull final AssetRef file, @NotNull final String from) {
            return this.path(file, Objects.requireNonNull(from, "from"));
        }

        /**
         * Returns the facts of a file the fixture holds in the revision a reference names.
         *
         * @param file the file
         * @return the facts, or empty
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @NotNull
        @Override
        public Optional<AssetInfo> info(@NotNull final AssetRef file) {
            return this.held(file).map(Held::info);
        }

        /**
         * Opens the bytes of a file the fixture holds in the revision a reference names.
         *
         * @param file the file
         * @return the bytes, or empty
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @NotNull
        @Override
        public Optional<InputStream> open(@NotNull final AssetRef file) {
            return this.held(file).map(held -> new Spending(held.stream()));
        }

        /**
         * Finds a file from the format's own place.
         *
         * @param relative the path
         * @return the file or a pending reference, or empty if the path leaves the project
         * @throws NullPointerException if {@code relative} is {@code null}
         */
        @NotNull
        @Override
        public Optional<AssetRef> byPath(@NotNull final String relative) {
            return this.find(relative, null);
        }

        /**
         * Finds a file from one of the format's files.
         *
         * @param relative the path
         * @param from     the path in the format's file set
         * @return the file or a pending reference, or empty if the path leaves the project
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public Optional<AssetRef> byPath(@NotNull final String relative, @NotNull final String from) {
            return this.find(relative, Objects.requireNonNull(from, "from"));
        }

        /**
         * Returns the file a reference names in the revision the fixture holds.
         *
         * @param file the reference
         * @return the file, or empty if the fixture does not hold it or holds another revision
         */
        @NotNull
        private Optional<Held> held(@NotNull final AssetRef file) {
            final Held held = FormatFixture.this.files.get(Objects.requireNonNull(file, "file").asset());
            final Integer pinned = file.revision();
            if (held == null || (pinned != null && pinned.intValue() != held.info().revision())) {
                return Optional.empty();
            }
            return Optional.of(held);
        }

        /**
         * Returns the relative path of a file or pending reference.
         *
         * @param file the reference
         * @param from the path in the file set, or {@code null} for the own place
         * @return the relative path, or empty
         */
        @NotNull
        private Optional<String> path(@NotNull final AssetRef file, @Nullable final String from) {
            final Held held = FormatFixture.this.files.get(Objects.requireNonNull(file, "file").asset());
            final String target = held != null ? held.path() : FormatFixture.this.pending.get(file.asset());
            return Optional.ofNullable(target).map(path -> ProjectPaths.relativize(
                    FormatFixture.this.directory(from), path));
        }

        /**
         * Resolves a path to a file, a pending reference or nothing, recording what found no file.
         *
         * @param relative the path
         * @param from     the path in the file set, or {@code null} for the own place
         * @return the reference, or empty if the path leaves the project
         */
        @NotNull
        private Optional<AssetRef> find(@NotNull final String relative, @Nullable final String from) {
            Objects.requireNonNull(relative, "relative");
            final Optional<String> resolved = ProjectPaths.resolve(FormatFixture.this.directory(from), relative);
            if (resolved.isEmpty()) {
                FormatFixture.this.unresolved.add(relative);
                return Optional.empty();
            }
            final UUID found = FormatFixture.this.filePaths.get(ProjectPaths.key(resolved.get()));
            if (found != null) {
                return Optional.of(AssetRef.of(found));
            }
            FormatFixture.this.unresolved.add(resolved.get());
            if (!isPlace(resolved.get())) {
                return Optional.empty();
            }
            final UUID pending = UUID.nameUUIDFromBytes(("pending:" + ProjectPaths.key(resolved.get()))
                    .getBytes(StandardCharsets.UTF_8));
            FormatFixture.this.pending.put(pending, resolved.get());
            return Optional.of(AssetRef.of(pending));
        }
    }

    /**
     * A stream that spends the fixture's budget as it is read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Spending extends FilterInputStream {

        /**
         * Creates the stream.
         *
         * @param input the bytes
         */
        Spending(@NotNull final InputStream input) {
            super(input);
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
                FormatFixture.this.spend(1);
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
                FormatFixture.this.spend(read);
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
                FormatFixture.this.spend(skipped);
            }
            return skipped;
        }
    }

    /**
     * The documents of the fixture as a format sees them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Links implements DocumentLinks {

        /**
         * Creates the view.
         */
        Links() {
        }

        /**
         * Returns the path of a document from the format's own place.
         *
         * @param documentId the document's id
         * @return the relative path, or empty if the fixture does not hold it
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
         * @return the relative path, or empty if the fixture does not hold it
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public Optional<String> relativePath(@NotNull final String documentId, @NotNull final String from) {
            return this.path(documentId, Objects.requireNonNull(from, "from"));
        }

        /**
         * Finds a document from the format's own place.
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
         * Finds a document from one of the format's files.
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
            return Optional.ofNullable(FormatFixture.this.documents.get(Objects.requireNonNull(documentId,
                    "documentId"))).map(path -> ProjectPaths.relativize(FormatFixture.this.directory(from), path));
        }

        /**
         * Resolves a path to a document, recording what found none.
         *
         * @param relative the path
         * @param from     the path in the file set, or {@code null} for the own place
         * @return the document's id, or empty
         */
        @NotNull
        private Optional<String> find(@NotNull final String relative, @Nullable final String from) {
            Objects.requireNonNull(relative, "relative");
            final Optional<String> resolved = ProjectPaths.resolve(FormatFixture.this.directory(from), relative);
            final String found = resolved.map(ProjectPaths::key).map(FormatFixture.this.documentPaths::get)
                    .orElse(null);
            if (found == null) {
                FormatFixture.this.unresolved.add(resolved.orElse(relative));
            }
            return Optional.ofNullable(found);
        }
    }
}
