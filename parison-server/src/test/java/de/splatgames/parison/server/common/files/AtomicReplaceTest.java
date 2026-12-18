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

package de.splatgames.parison.server.common.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Puts finished files in their place, also where the platform refuses to replace a file in use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AtomicReplaceTest {

    /**
     * Long ago.
     */
    private static final Instant LONG_AGO = Instant.parse("2020-01-01T00:00:00Z");

    /**
     * The directory of both files.
     */
    @TempDir
    private Path directory;

    /**
     * The finished file.
     */
    private Path source;

    /**
     * The file in place.
     */
    private Path target;

    @BeforeEach
    void write() throws IOException {
        this.source = Files.writeString(this.directory.resolve("source"), "new");
        this.target = Files.writeString(this.directory.resolve("target"), "old");
        Files.setLastModifiedTime(this.target, FileTime.from(LONG_AGO));
    }

    @Test
    @DisplayName("replaces the file in place")
    void replaces() throws IOException {
        AtomicReplace.move(this.source, this.target);

        assertThat(this.target).hasContent("new");
        assertThat(this.source).doesNotExist();
    }

    @Test
    @DisplayName("keeps a file in use that has the same bytes, and renews its time")
    void keepsTheSameBytes() throws IOException {
        Files.writeString(this.source, "old");
        final AtomicInteger calls = new AtomicInteger();

        AtomicReplace.move(this.source, this.target, true, (from, to) -> {
            calls.incrementAndGet();
            throw new AccessDeniedException(to.toString());
        });

        assertThat(calls).hasValue(1);
        assertThat(this.target).hasContent("old");
        assertThat(Files.getLastModifiedTime(this.target).toInstant()).isAfter(LONG_AGO);
    }

    @Test
    @DisplayName("tries again while a file with other bytes is in use")
    void triesAgain() throws IOException {
        final AtomicInteger calls = new AtomicInteger();

        AtomicReplace.move(this.source, this.target, true, (from, to) -> {
            if (calls.incrementAndGet() < 3) {
                throw new AccessDeniedException(to.toString());
            }
            replace(from, to);
        });

        assertThat(calls).hasValue(3);
        assertThat(this.target).hasContent("new");
    }

    @Test
    @DisplayName("fails with both files untouched if the file in place stays in use")
    void givesUp() {
        final AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> AtomicReplace.move(this.source, this.target, true, (from, to) -> {
            calls.incrementAndGet();
            throw new AccessDeniedException(to.toString());
        })).isInstanceOf(AccessDeniedException.class);

        assertThat(calls).hasValue(AtomicReplace.ATTEMPTS);
        assertThat(this.source).hasContent("new");
        assertThat(this.target).hasContent("old");
    }

    @Test
    @DisplayName("a missing file, another file system and a platform that never refuses fail at once")
    void failsAtOnce() {
        for (final IOException failure : new IOException[] {new NoSuchFileException("source"),
            new AtomicMoveNotSupportedException("source", "target", "another file system")}) {
            final AtomicInteger calls = new AtomicInteger();
            assertThatThrownBy(() -> AtomicReplace.move(this.source, this.target, true, (from, to) -> {
                calls.incrementAndGet();
                throw failure;
            })).isSameAs(failure);
            assertThat(calls).hasValue(1);
        }
        final AccessDeniedException refused = new AccessDeniedException("target");
        final AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> AtomicReplace.move(this.source, this.target, false, (from, to) -> {
            calls.incrementAndGet();
            throw refused;
        })).isSameAs(refused);
        assertThat(calls).hasValue(1);
    }

    /**
     * Renames a file over another.
     *
     * @param from the file
     * @param to   its new path
     * @throws IOException if it cannot be renamed
     */
    private static void replace(@NotNull final Path from, @NotNull final Path to) throws IOException {
        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
