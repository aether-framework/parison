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
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Reads uploads of files from elsewhere within their limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ForeignUploadTest {

    /**
     * The budget of the tests: files of up to 1,000 bytes, everything else as by default.
     */
    @NotNull
    private static final ForeignUpload.Budget BUDGET = ForeignUpload.Budget.forFiles(1_000);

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
     * The uploads read in a test, closed after it.
     */
    @NotNull
    private final List<AutoCloseable> opened = new ArrayList<>();

    @BeforeEach
    void createTemporaryFiles() {
        this.temporary = new TemporaryFiles(new DataDirectory(this.data.toString()));
    }

    @AfterEach
    void closeUploads() throws Exception {
        for (final AutoCloseable each : this.opened) {
            each.close();
        }
    }

    @Test
    @DisplayName("a directory entry that carries data is refused after one buffer, however much it would inflate to")
    void refusesDataInDirectoryEntries() {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("art/"));
            final byte[] zeros = new byte[1 << 20];
            for (int index = 0; index < 64; index++) {
                zip.write(zeros);
            }
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("art/a.csv"));
            zip.write(bytes("key,en\n"));
            zip.closeEntry();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }

        assertThatThrownBy(() -> this.read(bytes.toByteArray())).isInstanceOf(ApiException.class)
                .hasMessage("The directory entry art/ carries data; a directory has none");
    }

    @Test
    @DisplayName("the default budget gives each file the limit of one file, and the upload 10,000 entries, 2 GiB of "
            + "files and 1 GiB left out")
    void hasTheDefaultBudget() {
        assertThat(ForeignUpload.Budget.forFiles(64L << 20))
                .isEqualTo(new ForeignUpload.Budget(10_000, 67_108_864L, 2_147_483_648L, 1_073_741_824L));
        assertThatThrownBy(() -> ForeignUpload.Budget.forFiles(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("unpacks the files into temporary files that closing removes, and a refused upload leaves none")
    void unpacksIntoTemporaryFiles() throws IOException {
        final ForeignUpload upload = this.read(zip(Map.of("a.csv", bytes("key,en\n"), "b/c.txt", bytes("x"))));
        final TemporaryFile file = upload.files().get("a.csv");

        assertThat(file.bytes(100)).isEqualTo(bytes("key,en\n"));
        assertThat(this.leftovers()).hasSize(2);
        upload.close();
        assertThat(this.leftovers()).isEmpty();
        final Map<String, byte[]> big = new LinkedHashMap<>();
        big.put("a.csv", bytes("key,en\n"));
        big.put("b.bin", new byte[1_001]);
        assertThatThrownBy(() -> this.read(zip(big))).isInstanceOf(ApiException.class)
                .hasMessage("The file b.bin is larger than 1000 bytes");
        assertThat(this.leftovers()).isEmpty();
    }

    @Test
    @DisplayName("leaves out the zipped folder, suggests its name, and keeps empty directories")
    void stripsTheZippedFolder() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("game/", null);
        files.put("game/levels/", null);
        files.put("game/levels/empty/", null);
        files.put("game/ui.csv", bytes("key,en"));
        files.put("game/texts/en.yaml", bytes("a: b"));

        final ForeignUpload upload = this.read(zip(files));

        assertThat(upload.wrapper()).isEqualTo("game");
        assertThat(upload.files().keySet()).containsExactly("ui.csv", "texts/en.yaml");
        assertThat(upload.directories()).containsExactly("levels", "levels/empty", "texts");
        assertThat(upload.parisonArchive()).isFalse();
    }

    @Test
    @DisplayName("keeps every path when the top holds a file or several entries")
    void keepsATopWithSeveralEntries() {
        assertThat(this.read(zip(Map.of("a/x.csv", bytes("1"), "b/y.csv", bytes("2")))).wrapper()).isNull();
        assertThat(this.read(zip(Map.of("a/x.csv", bytes("1"), "top.csv", bytes("2")))).wrapper()).isNull();
        assertThat(this.read(zip(Map.of("top.csv", bytes("2")))).files()).containsKey("top.csv");
    }

    @Test
    @DisplayName("leaves out and counts what operating systems and version control add")
    void leavesOutSystemFiles() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("ui.csv", bytes("key,en"));
        files.put("__MACOSX/._ui.csv", bytes("x"));
        files.put(".DS_Store", bytes("x"));
        files.put("art/Thumbs.db", bytes("x"));
        files.put("art/desktop.ini", bytes("x"));
        files.put(".git/HEAD", bytes("ref"));
        files.put(".git/objects/ab", bytes("x"));
        files.put("._ui.csv", bytes("x"));

        final ForeignUpload upload = this.read(zip(files));

        assertThat(upload.files().keySet()).containsExactly("ui.csv");
        assertThat(upload.systemFiles()).isEqualTo(7);
    }

    @Test
    @DisplayName("recognizes a Parison export by its project.json, with or without .parison")
    void recognizesParisonArchives() {
        assertThat(this.read(zip(Map.of("project.json", bytes("{}"), ".parison/documents/a.json",
                bytes("{}")))).parisonArchive()).isTrue();
        assertThat(this.read(zip(Map.of("project.json", bytes("{\"parisonVersion\":\"0.1.0\"}"))))
                .parisonArchive()).isTrue();
        assertThat(this.read(zip(Map.of("project.json", bytes("{\"name\":\"npm\"}"))))
                .parisonArchive()).isFalse();
    }

    @Test
    @DisplayName("refuses an upload whose files together decompress to more than the limit, while it reads")
    void refusesTooMuchInAll() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("a.bin", new byte[600]);
        files.put("b.bin", new byte[600]);

        assertThatThrownBy(() -> this.read(zip(files), 1000)).isInstanceOf(ApiException.class)
                .hasMessage("The files of the upload are larger than 1000 bytes together; bring them in in parts");
        assertThat(this.read(zip(files), 1200).files()).hasSize(2);
    }

    @Test
    @DisplayName("counts what it leaves out as it reads past it, and refuses an entry beyond the limit there too")
    void boundsWhatItLeavesOut() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("__MACOSX/._a.bin", new byte[(int) BUDGET.entryBytes() + 1]);
        files.put("a.csv", bytes("key,en\n"));

        assertThatThrownBy(() -> this.read(zip(files))).isInstanceOf(ApiException.class)
                .hasMessageStartingWith("The entries the upload leaves out, such as __MACOSX/._a.bin, are larger");
        final Map<String, byte[]> small = new LinkedHashMap<>();
        small.put("__MACOSX/._a.bin", new byte[1000]);
        small.put("a.csv", bytes("key,en\n"));
        assertThat(this.read(zip(small)).systemFiles()).isEqualTo(1);
    }

    @Test
    @DisplayName("refuses an entry deeper than any project nests before anything walks it")
    void refusesDeepPaths() {
        final String deep = "d/".repeat(ForeignUpload.MAX_SEGMENTS) + "x.csv";

        assertThatThrownBy(() -> this.read(zip(Map.of(deep, bytes("1"))))).isInstanceOf(ApiException.class)
                .hasMessageEndingWith("lies more than " + ForeignUpload.MAX_SEGMENTS + " folders deep");
        assertThat(this.read(zip(Map.of("d/".repeat(ForeignUpload.MAX_SEGMENTS - 1) + "x.csv",
                bytes("1")))).files()).hasSize(1);
    }

    @Test
    @DisplayName("refuses an entry given twice and an empty upload")
    void refusesRepeatsAndNothing() {
        assertThatThrownBy(() -> this.read(new byte[0])).isInstanceOf(ApiException.class)
                .hasMessage("The upload is empty or not a ZIP file");
        assertThatThrownBy(() -> this.read(twice())).isInstanceOf(ApiException.class)
                .hasMessageStartingWith("The upload");
    }

    @Test
    @DisplayName("finds symbolic links in the central directory and nothing in what is not a ZIP")
    void findsLinks() {
        final byte[] plain = zip(Map.of("a.txt", bytes("x"), "b.txt", bytes("y")));

        assertThat(ForeignUpload.symlinks(plain)).isEmpty();
        assertThat(ForeignUpload.symlinks(bytes("no zip at all"))).isEmpty();
        assertThat(ForeignUpload.symlinks(asLink(plain, "b.txt"))).containsExactly("b.txt");
        final ForeignUpload.CentralDirectory central = ForeignUpload.centralDirectory(
                this.file(asLink(plain, "b.txt")).path());
        assertThat(central).isNotNull();
        assertThat(central.links()).containsExactly("b.txt");
        assertThat(central.names()).containsExactlyInAnyOrder("a.txt", "b.txt");
        assertThat(ForeignUpload.centralDirectory(this.file(bytes("no zip at all")).path())).isNull();
        assertThat(ForeignUpload.centralDirectory(this.file(new byte[0]).path())).isNull();
    }

    @Test
    @DisplayName("an entry whose local name the central directory does not list is refused, so a link cannot hide "
            + "behind another name")
    void refusesEntriesTheDirectoryDoesNotList() {
        final byte[] zip = zip(Map.of("a.txt", bytes("1"), "b.txt", bytes("2")));
        final byte[] wanted = bytes("b.txt");
        for (int at = 0; at + 30 + wanted.length <= zip.length; at++) {
            if (zip[at] == 0x50 && zip[at + 1] == 0x4b && zip[at + 2] == 3 && zip[at + 3] == 4
                    && new String(zip, at + 30, wanted.length, StandardCharsets.UTF_8).equals("b.txt")) {
                zip[at + 30] = 'c';
            }
        }

        assertThatThrownBy(() -> this.read(zip)).isInstanceOf(ApiException.class)
                .hasMessage("The upload's entry c.txt is missing from its central directory; the ZIP file is damaged "
                        + "or was made to hide something");
    }

    @Test
    @DisplayName("a damaged or random upload is refused with a sentence, never with another failure")
    void refusesDamagedUploads() {
        final Random random = new Random(20261129L);
        final byte[] good = zip(Map.of("ui.csv", bytes("key,en\na,b\n"), "art/logo.png", new byte[300]));
        for (int round = 0; round < 500; round++) {
            final byte[] data = round % 2 == 0 ? good.clone() : new byte[random.nextInt(400)];
            if (round % 2 == 0) {
                for (int flip = 0; flip < 1 + random.nextInt(8); flip++) {
                    data[random.nextInt(data.length)] = (byte) random.nextInt(256);
                }
            } else {
                random.nextBytes(data);
            }
            try {
                final ForeignUpload upload = this.read(data, 1 << 20);
                assertThat(upload.files().keySet()).allMatch(path -> !path.startsWith("/") && !path.contains(".."));
            } catch (final ApiException refused) {
                assertThat(refused.getMessage()).startsWith("The ");
            }
        }
    }

    /**
     * Writes a ZIP whose entry appears twice, which a ZIP writer refuses, by renaming one entry in the bytes.
     *
     * @return the ZIP bytes
     */
    @NotNull
    private static byte[] twice() {
        final byte[] zip = zip(Map.of("a.txt", bytes("1"), "b.txt", bytes("2")));
        final String text = new String(zip, StandardCharsets.ISO_8859_1).replace("b.txt", "a.txt");
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    /**
     * Marks an entry of a ZIP as a symbolic link made on Unix, in its central directory.
     *
     * @param zip  the ZIP bytes
     * @param name the entry
     * @return the changed bytes
     */
    @NotNull
    private static byte[] asLink(@NotNull final byte[] zip, @NotNull final String name) {
        final byte[] changed = zip.clone();
        final byte[] wanted = name.getBytes(StandardCharsets.UTF_8);
        for (int at = 0; at + 46 + wanted.length <= changed.length; at++) {
            if (changed[at] == 0x50 && changed[at + 1] == 0x4b && changed[at + 2] == 1 && changed[at + 3] == 2
                    && (changed[at + 28] & 0xFF) == wanted.length
                    && new String(changed, at + 46, wanted.length, StandardCharsets.UTF_8).equals(name)) {
                changed[at + 5] = 3;
                changed[at + 40] = (byte) 0xFF;
                changed[at + 41] = (byte) 0xA1;
                return changed;
            }
        }
        throw new IllegalArgumentException("The ZIP has no entry " + name);
    }

    /**
     * Reads an upload with the tests' budget.
     *
     * @param zip the ZIP bytes
     * @return what it holds, closed after the test
     */
    @NotNull
    private ForeignUpload read(@NotNull final byte[] zip) {
        return this.read(zip, BUDGET.totalBytes());
    }

    /**
     * Reads an upload with the tests' budget and a limit on all files together.
     *
     * @param zip      the ZIP bytes
     * @param maxTotal the most bytes of all files together
     * @return what it holds, closed after the test
     */
    @NotNull
    private ForeignUpload read(@NotNull final byte[] zip, final long maxTotal) {
        try (TemporaryFile upload = this.file(zip)) {
            final ForeignUpload read = ForeignUpload.read(upload, BUDGET.withTotalBytes(maxTotal), this.temporary);
            this.opened.add(read);
            return read;
        }
    }

    /**
     * Writes bytes into a temporary file.
     *
     * @param bytes the bytes
     * @return the file, closed after the test
     */
    @NotNull
    private TemporaryFile file(@NotNull final byte[] bytes) {
        try {
            final TemporaryFile file = this.temporary.copy(new ByteArrayInputStream(bytes), bytes.length);
            this.opened.add(file);
            return file;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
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
     * Encodes a text as UTF-8.
     *
     * @param text the text
     * @return the bytes
     */
    @NotNull
    private static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Writes a ZIP.
     *
     * @param files the files by path in order; a {@code null} value is a directory entry
     * @return the ZIP bytes
     */
    @NotNull
    private static byte[] zip(@NotNull final Map<String, byte[]> files) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (final Map.Entry<String, byte[]> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                if (file.getValue() != null) {
                    zip.write(file.getValue());
                }
                zip.closeEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();
    }
}
