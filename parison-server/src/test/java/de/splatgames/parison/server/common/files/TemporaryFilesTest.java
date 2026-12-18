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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Creates, fills and removes temporary files below the data directory, and sweeps away what an earlier run left.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TemporaryFilesTest {

    /**
     * The data directory of a test.
     */
    @TempDir
    Path data;

    @Test
    @DisplayName("a recovery command leaves the files of a running server alone")
    void recoveryCommandRemovesNothing() throws IOException {
        final DataDirectory root = new DataDirectory(this.data.toString());
        final TemporaryFiles server = new TemporaryFiles(root);
        final Path spooled = Files.writeString(server.multipartDirectory().resolve("upload_1.tmp"), "part");
        try (TemporaryFile export = server.create()) {
            new TemporaryFiles(root, true);

            assertThat(server.directory()).isDirectoryContaining(file -> file.getFileName().toString()
                    .startsWith(TemporaryFiles.PREFIX));
            assertThat(spooled).exists();
            assertThat(export.size()).isZero();
        }
        new TemporaryFiles(root, false);
        assertThat(spooled).doesNotExist();
    }

    @Test
    @DisplayName("creates its directories below the data directory and the file it hands out is removed on close")
    void createsAndRemoves() throws IOException {
        final TemporaryFiles temporary = new TemporaryFiles(new DataDirectory(this.data.toString()));
        final TemporaryFile file = temporary.create();
        try (OutputStream output = file.output()) {
            output.write("hello".getBytes(StandardCharsets.UTF_8));
        }

        assertThat(temporary.directory()).isEqualTo(this.data.toAbsolutePath().normalize().resolve("tmp"));
        assertThat(temporary.multipartDirectory()).isDirectory().hasParent(temporary.directory());
        assertThat(file.path()).hasParent(temporary.directory()).isRegularFile();
        assertThat(file.size()).isEqualTo(5);
        assertThat(file.head(3)).isEqualTo("hel".getBytes(StandardCharsets.UTF_8));
        assertThat(file.bytes(5)).isEqualTo("hello".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> file.bytes(4)).isInstanceOf(IllegalStateException.class);
        final Path path = file.path();
        file.close();
        file.close();
        assertThat(path).doesNotExist();
        assertThatThrownBy(file::size).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(file::open).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("copies a stream up to one byte past the limit, so a caller tells a stream over the limit")
    void copiesUpToTheLimit() throws IOException {
        final TemporaryFiles temporary = new TemporaryFiles(new DataDirectory(this.data.toString()));
        final byte[] bytes = new byte[100];

        try (TemporaryFile within = temporary.copy(new ByteArrayInputStream(bytes), 100);
             TemporaryFile over = temporary.copy(new ByteArrayInputStream(bytes), 99)) {
            assertThat(within.size()).isEqualTo(100);
            assertThat(over.size()).isEqualTo(100);
        }
        try (TemporaryFile beyond = temporary.copy(new ByteArrayInputStream(new byte[1000]), 10)) {
            assertThat(beyond.size()).isEqualTo(11);
        }
        assertThatThrownBy(() -> temporary.copy(new ByteArrayInputStream(bytes), -1))
                .isInstanceOf(IllegalArgumentException.class);
        try (Stream<Path> left = Files.list(temporary.directory())) {
            assertThat(left.filter(Files::isRegularFile).count()).isZero();
        }
    }

    @Test
    @DisplayName("a stream that takes the file over removes it when it is closed")
    void handsTheFileToAStream() throws IOException {
        final TemporaryFiles temporary = new TemporaryFiles(new DataDirectory(this.data.toString()));
        final TemporaryFile file = temporary.copy(new ByteArrayInputStream(new byte[] {1, 2, 3}), 10);
        final Path path = file.path();

        try (InputStream input = file.openRemovingOnClose()) {
            assertThat(input.readAllBytes()).containsExactly(1, 2, 3);
            assertThat(path).exists();
            assertThatThrownBy(file::path).isInstanceOf(IllegalStateException.class);
        }
        assertThat(path).doesNotExist();
        file.close();
    }

    @Test
    @DisplayName("at start removes the temporary files and spooled parts a crash left, and nothing else")
    void sweepsLeftovers() throws IOException {
        final Path tmp = Files.createDirectories(this.data.resolve("tmp"));
        final Path multipart = Files.createDirectories(tmp.resolve("multipart"));
        final Path leftover = Files.writeString(tmp.resolve("parison-123.tmp"), "x");
        final Path spooled = Files.writeString(multipart.resolve("upload_1.tmp"), "x");
        final Path foreign = Files.writeString(tmp.resolve("notes.txt"), "keep");
        final Path nested = Files.createDirectories(tmp.resolve("parison-dir.tmp"));
        final Path inside = Files.writeString(nested.resolve("parison-inner.tmp"), "keep");
        final Path outside = Files.writeString(this.data.resolve("parison-outside.tmp"), "keep");

        new TemporaryFiles(new DataDirectory(this.data.toString()));

        assertThat(leftover).doesNotExist();
        assertThat(spooled).doesNotExist();
        assertThat(foreign).exists();
        assertThat(inside).exists();
        assertThat(outside).exists();
    }

    @Test
    @DisplayName("refuses to start on a temporary directory that is a link, since it removes what it finds there")
    void refusesALinkedDirectory() throws IOException {
        final Path elsewhere = Files.createDirectories(this.data.resolve("elsewhere"));
        final Path victim = Files.writeString(elsewhere.resolve("parison-1.tmp"), "keep");
        final Path data = Files.createDirectories(this.data.resolve("data"));
        Files.createSymbolicLink(data.resolve("tmp"), elsewhere);

        assertThatThrownBy(() -> new TemporaryFiles(new DataDirectory(data.toString())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("is a link or no directory");
        assertThat(victim).exists();
    }
}
