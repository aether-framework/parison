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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.files.DataDirectory;
import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.files.TemporaryFiles;
import de.splatgames.parison.server.common.web.ApiException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests that {@link ArchiveReader} refuses archives that inflate far beyond their size before they fill the disk, and
 * keeps what it unpacks in temporary files only while they are needed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ArchiveReaderTest {

    /**
     * The budget of the tests: entries of 1,000 bytes, 3,000 bytes kept and 20,000 bytes in all.
     */
    @NotNull
    private static final ArchiveReader.Budget BUDGET = new ArchiveReader.Budget(10_000, 1_000, 3_000, 20_000);

    /**
     * The data directory of a test.
     */
    @TempDir
    Path data;

    /**
     * The temporary files of a test.
     */
    private TemporaryFiles temporary;

    @BeforeEach
    void createTemporaryFiles() {
        this.temporary = new TemporaryFiles(new DataDirectory(this.data.toString()));
    }

    @Test
    @DisplayName("a directory entry that carries data is refused after one buffer, however much it would inflate to")
    void refusesDataInDirectoryEntries() throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("dir/"));
            final byte[] zeros = new byte[1 << 20];
            for (int index = 0; index < 64; index++) {
                zip.write(zeros);
            }
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry(".parison/documents/a.json"));
            zip.write(new byte[] {'{', '}'});
            zip.closeEntry();
        }
        final byte[] archive = bytes.toByteArray();

        assertThatThrownBy(() -> this.read(archive, ".parison/")).isInstanceOf(ApiException.class)
                .hasMessage("The directory entry dir/ carries data; a directory has none");
        assertThat(this.leftovers()).isEmpty();
    }

    @Test
    @DisplayName("the default budget gives each entry the limit of one file, 2 GiB kept and 4 GiB in all")
    void hasTheDefaultBudget() {
        assertThat(ArchiveReader.Budget.forFiles(64L << 20))
                .isEqualTo(new ArchiveReader.Budget(10_000, 67_108_864L, 2_147_483_648L, 4_294_967_296L));
        assertThatThrownBy(() -> new ArchiveReader.Budget(10_000, 1, 1, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("refuses an archive whose kept entries inflate beyond the budget, though each is within its limit, "
            + "and removes what it unpacked")
    void refusesKeptEntriesBeyondTheBudget() throws IOException {
        final byte[] archive = zeros(".parison/documents/", 5);

        assertThatThrownBy(() -> this.read(archive, ".parison/")).isInstanceOf(ApiException.class)
                .hasMessageContaining("bytes of project data after unpacking");
        assertThat(this.leftovers()).isEmpty();
    }

    @Test
    @DisplayName("counts entries it does not keep without holding them, and refuses them beyond the total budget")
    void countsSkippedEntries() throws IOException {
        final byte[] skipped = zeros("assets/", 5);
        try (ArchiveReader.Entries read = this.read(skipped, ".parison/")) {
            assertThat(read.files()).isEmpty();
        }

        final byte[] huge = zeros("assets/", 21);
        assertThatThrownBy(() -> this.read(huge, ".parison/")).isInstanceOf(ApiException.class)
                .hasMessageContaining("after unpacking");
    }

    @Test
    @DisplayName("still refuses one entry beyond its own limit, kept or not")
    void refusesOneEntryBeyondItsLimit() throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("assets/big.bin"));
            zip.write(new byte[(int) BUDGET.entryBytes() + 1]);
            zip.closeEntry();
        }
        final byte[] archive = bytes.toByteArray();

        assertThatThrownBy(() -> this.read(archive, "nothing/")).isInstanceOf(ApiException.class)
                .hasMessageContaining("is larger than " + BUDGET.entryBytes());
        assertThatThrownBy(() -> this.read(archive, "assets/")).isInstanceOf(ApiException.class)
                .hasMessageContaining("is larger than " + BUDGET.entryBytes());
        assertThat(this.leftovers()).isEmpty();
    }

    @Test
    @DisplayName("unpacks each kept entry into a temporary file that closing removes")
    void unpacksKeptEntries() throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(".parison/documents/a.json"));
            zip.write("{\"a\":1}".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("art/logo.png"));
            zip.write(new byte[10]);
            zip.closeEntry();
        }

        final ArchiveReader.Entries read = this.read(bytes.toByteArray(), ".parison/");

        assertThat(read.files().keySet()).containsExactly(".parison/documents/a.json");
        assertThat(read.get(".parison/documents/a.json").bytes(100))
                .isEqualTo("{\"a\":1}".getBytes(StandardCharsets.UTF_8));
        assertThat(read.get("art/logo.png")).isNull();
        assertThat(this.leftovers()).hasSize(1);
        read.close();
        read.close();
        assertThat(this.leftovers()).isEmpty();
    }

    /**
     * Reads an archive with the tests' budget, keeping the entries below one directory.
     *
     * @param archive the archive bytes
     * @param kept    the directory whose entries are kept, ending in {@code /}
     * @return the kept entries
     * @throws IOException if the archive cannot be written to a temporary file
     */
    @NotNull
    private ArchiveReader.Entries read(@NotNull final byte[] archive, @NotNull final String kept) throws IOException {
        try (TemporaryFile file = this.temporary.copy(new ByteArrayInputStream(archive), archive.length)) {
            return ArchiveReader.read(file, path -> path.startsWith(kept), BUDGET, this.temporary);
        }
    }

    /**
     * Lists the temporary files that exist.
     *
     * @return their paths
     * @throws IOException if the directory cannot be listed
     */
    @NotNull
    private List<Path> leftovers() throws IOException {
        try (Stream<Path> files = Files.list(this.temporary.directory())) {
            return files.filter(Files::isRegularFile).toList();
        }
    }

    /**
     * Writes an archive of entries of zeros, each as large as one entry may be.
     *
     * @param directory the directory of the entries
     * @param count     how many entries
     * @return the archive, a small fraction of what it inflates to
     * @throws IOException if the archive cannot be written
     */
    @NotNull
    private static byte[] zeros(@NotNull final String directory, final int count) throws IOException {
        final byte[] zeros = new byte[(int) BUDGET.entryBytes()];
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (int index = 0; index < count; index++) {
                zip.putNextEntry(new ZipEntry(directory + index + ".json"));
                zip.write(zeros);
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
