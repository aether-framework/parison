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

package de.splatgames.parison.server.content.blob.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.files.DataDirectory;
import de.splatgames.parison.server.common.files.TemporaryFiles;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Keeps content as files laid out by hash below the data directory, written atomically and removed under the
 * collector's rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FileSystemBlobStoreTest {

    /**
     * The SHA-256 of {@code abc}.
     */
    @NotNull
    private static final String ABC = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    /**
     * The data directory of a test.
     */
    @TempDir
    Path data;

    /**
     * The temporary files of a test.
     */
    private TemporaryFiles temporary;

    /**
     * The store under test.
     */
    private FileSystemBlobStore store;

    @BeforeEach
    void createStore() {
        final DataDirectory directory = new DataDirectory(this.data.toString());
        this.temporary = new TemporaryFiles(directory);
        this.store = new FileSystemBlobStore(directory, this.temporary);
    }

    @Test
    @DisplayName("stages content while hashing it, and a commit lays it out as sha256/ab/cd/<hash>")
    void stagesAndCommits() throws IOException {
        final BlobHash hash;
        try (BlobStore.Staged staged = this.store.stage(input("abc"), 3)) {
            hash = staged.hash();
            assertThat(staged.size()).isEqualTo(3);
            assertThat(this.store.contains(hash)).isFalse();
            try (InputStream read = staged.open()) {
                assertThat(read.readAllBytes()).isEqualTo(bytes("abc"));
            }
            this.store.commit(staged);
            assertThatThrownBy(staged::open).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> this.store.commit(staged)).isInstanceOf(IllegalStateException.class);
        }

        assertThat(hash.hex()).isEqualTo(ABC);
        final Path file = this.data.resolve("blobs/sha256/ba/78/" + ABC);
        assertThat(file).isRegularFile().hasContent("abc");
        assertThat(this.store.contains(hash)).isTrue();
        try (InputStream read = this.store.open(hash)) {
            assertThat(read.readAllBytes()).isEqualTo(bytes("abc"));
        }
        assertThat(this.temporaryFiles()).isEmpty();
    }

    @Test
    @DisplayName("refuses content beyond the limit while it streams, keeps nothing of it, and discards what is not "
            + "committed")
    void refusesAndDiscards() throws IOException {
        assertThatThrownBy(() -> this.store.stage(input("abcd"), 3)).isInstanceOf(BlobTooLargeException.class)
                .hasMessage("The content is larger than 3 bytes");
        final BlobStore.Staged staged = this.store.stage(input("abc"), 3);
        staged.close();
        staged.close();

        assertThat(this.temporaryFiles()).isEmpty();
        assertThat(this.store.contains(new BlobHash(ABC))).isFalse();
        assertThatThrownBy(() -> this.store.open(new BlobHash(ABC))).isInstanceOf(NoSuchFileException.class);
    }

    @Test
    @DisplayName("committing content it holds already replaces it with the same bytes and renews its time")
    void commitsTheSameContentTwice() throws IOException {
        this.commit("abc");
        final Path file = this.store.pathOf(new BlobHash(ABC));
        Files.setLastModifiedTime(file, FileTime.from(Instant.parse("2026-01-01T00:00:00Z")));

        this.commit("abc");

        assertThat(file).hasContent("abc");
        assertThat(Files.getLastModifiedTime(file).toInstant()).isAfter(Instant.parse("2026-06-01T00:00:00Z"));
    }

    @Test
    @DisplayName("lists every content file, and nothing else that lies in its directories")
    void listsContent() throws IOException {
        final BlobHash abc = this.commit("abc");
        final BlobHash other = this.commit("other");
        Files.writeString(this.data.resolve("blobs/sha256/ba/78/notes.txt"), "x");
        Files.writeString(this.data.resolve("blobs/sha256/ba/78/" + other.hex()), "misplaced");
        Files.createDirectories(this.data.resolve("blobs/sha256/zz/00"));
        final List<BlobStore.Stored> listed = new ArrayList<>();

        this.store.forEach(listed::add);

        assertThat(listed).extracting(BlobStore.Stored::hash).containsExactlyInAnyOrder(abc, other);
        assertThat(listed).filteredOn(stored -> stored.hash().equals(abc)).singleElement()
                .extracting(BlobStore.Stored::size).isEqualTo(3L);
    }

    @Test
    @DisplayName("removes content without a row only if it is old enough and still has no row when it is out of "
            + "reach, and puts it back otherwise")
    void removesUnreferencedContent() throws IOException {
        final BlobHash hash = this.commit("abc");
        final Path file = this.store.pathOf(hash);
        Files.setLastModifiedTime(file, FileTime.from(Instant.parse("2026-01-01T00:00:00Z")));
        final Instant cutoff = Instant.parse("2026-02-01T00:00:00Z");

        assertThat(this.store.deleteUnreferenced(hash, Instant.parse("2025-12-01T00:00:00Z"), () -> true)).isFalse();
        assertThat(this.store.deleteUnreferenced(hash, cutoff, () -> false)).isFalse();
        assertThat(file).hasContent("abc");
        assertThat(this.store.deleteUnreferenced(hash, cutoff, () -> true)).isTrue();
        assertThat(file).doesNotExist();
        assertThat(this.store.deleteUnreferenced(hash, cutoff, () -> true)).isFalse();
        assertThat(this.temporaryFiles()).isEmpty();
        this.store.delete(hash);
    }

    @Test
    @DisplayName("keeps the bytes when asking the database again fails, and passes the failure on")
    void keepsContentWhenTheRecheckFails() throws IOException {
        final BlobHash hash = this.commit("abc");
        final Path file = this.store.pathOf(hash);
        Files.setLastModifiedTime(file, FileTime.from(Instant.parse("2026-01-01T00:00:00Z")));

        assertThatThrownBy(() -> this.store.deleteUnreferenced(hash, Instant.parse("2026-02-01T00:00:00Z"), () -> {
            throw new IllegalStateException("the database is gone");
        })).isInstanceOf(IllegalStateException.class).hasMessage("the database is gone");

        assertThat(file).hasContent("abc");
        assertThat(this.data.resolve("blobs/quarantine")).isEmptyDirectory();
    }

    @Test
    @DisplayName("a start puts back what a crash left in quarantine and removes what it left in staging")
    void recoversAfterACrash() throws IOException {
        final BlobHash kept = this.commit("abc");
        final BlobHash twice = this.commit("other");
        Files.move(this.store.pathOf(kept), this.data.resolve("blobs/quarantine/" + kept.hex()));
        Files.writeString(this.data.resolve("blobs/quarantine/" + twice.hex()), "other");
        Files.writeString(this.data.resolve("blobs/staging/staging-1.tmp"), "half");

        final FileSystemBlobStore restarted = new FileSystemBlobStore(new DataDirectory(this.data.toString()),
                this.temporary);

        assertThat(restarted.pathOf(kept)).hasContent("abc");
        assertThat(restarted.pathOf(twice)).hasContent("other");
        assertThat(this.data.resolve("blobs/quarantine")).isEmptyDirectory();
        assertThat(this.data.resolve("blobs/staging")).isEmptyDirectory();
    }

    @Test
    @DisplayName("a commit forces every directory it creates into its parent, and the file into its directory")
    void forcesNewDirectories() throws IOException {
        final List<Path> forced = new ArrayList<>();
        final FileSystemBlobStore watched = new FileSystemBlobStore(new DataDirectory(this.data.toString()),
                this.temporary) {

            @Override
            void force(@NotNull final Path path, final boolean directory) throws IOException {
                forced.add(path);
                super.force(path, directory);
            }
        };
        final Path root = this.data.resolve("blobs/sha256").toAbsolutePath().normalize();

        try (BlobStore.Staged staged = watched.stage(input("abc"), 3)) {
            watched.commit(staged);
        }

        assertThat(forced).containsExactly(root, root.resolve("ba"), root.resolve("ba/78"));
    }

    /**
     * Stages and commits text.
     *
     * @param text the content
     * @return its hash
     * @throws IOException if the store fails
     */
    @NotNull
    private BlobHash commit(@NotNull final String text) throws IOException {
        try (BlobStore.Staged staged = this.store.stage(input(text), 100)) {
            this.store.commit(staged);
            return staged.hash();
        }
    }

    /**
     * Lists the temporary files that exist.
     *
     * @return their paths
     * @throws IOException if the directory cannot be listed
     */
    @NotNull
    private List<Path> temporaryFiles() throws IOException {
        try (Stream<Path> files = Files.list(this.temporary.directory())) {
            return files.filter(Files::isRegularFile).toList();
        }
    }

    /**
     * Returns text as a stream.
     *
     * @param text the text
     * @return the stream of its UTF-8 bytes
     */
    @NotNull
    private static InputStream input(@NotNull final String text) {
        return new ByteArrayInputStream(bytes(text));
    }

    /**
     * Encodes text as UTF-8.
     *
     * @param text the text
     * @return the bytes
     */
    @NotNull
    private static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
