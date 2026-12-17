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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.code_intelligence.jazzer.junit.FuzzTest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests file recognition, file heads and export shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class FileRecognitionTest {

    @Test
    @DisplayName("an extension matches without regard to case, needs a name before it, and may have several parts")
    void matchesExtensions() {
        final FileRecognition csv = FileRecognition.extensions("CSV", "tsv");
        final FileRecognition cast = FileRecognition.extensions("cast.json");

        assertThat(csv.extensions()).containsExactly("csv", "tsv");
        assertThat(csv.matches(head("Signposts.CSV", "key,en"))).isTrue();
        assertThat(csv.matches(head("dir/ui.tsv", ""))).isTrue();
        assertThat(csv.matches(head(".csv", "key"))).isFalse();
        assertThat(csv.matches(head("ui.csv.bak", "key"))).isFalse();
        assertThat(cast.matches(head("harbor.cast.json", "{}"))).isTrue();
        assertThat(cast.matches(head("harbor.json", "{}"))).isFalse();
        assertThat(csv.matches(List.of(head("a.csv", "")))).isFalse();
        assertThat(csv.isDirectory()).isFalse();
        assertThat(csv.sniffBytes()).isZero();
    }

    @Test
    @DisplayName("an extension may hold single hyphens inside its parts, as Tiled's project files do")
    void matchesHyphenatedExtensions() {
        final FileRecognition project = FileRecognition.extensions("tiled-project");

        assertThat(project.extensions()).containsExactly("tiled-project");
        assertThat(project.matches(head("Starely.tiled-project", "{}"))).isTrue();
        assertThat(project.matches(head("Starely.project", "{}"))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ".csv", "c sv", "csv.", "a..b", "ü", "abcdefghijklmnopqrstuvwxyzabcdefg", "-csv",
        "csv-", "a--b", "a.-b", "a-.b"})
    @DisplayName("an invalid extension is refused")
    void refusesInvalidExtensions(@NotNull final String extension) {
        assertThatThrownBy(() -> FileRecognition.extensions(extension)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid extension");
    }

    @Test
    @DisplayName("an extension given twice and null arguments are refused")
    void refusesRepeatsAndNull() {
        assertThatThrownBy(() -> FileRecognition.extensions("csv", "CSV"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("The extension CSV is given twice");
        assertThatThrownBy(() -> FileRecognition.extensions(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FileRecognition.extensions("csv", (String) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FileRecognition.directoryOf(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FileRecognition.extensions("csv").sniff(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FileRecognition.extensions("csv").matches((FileHead) null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a sniff decides among files of the extension, sees only its budget and replaces an earlier one")
    void sniffs() {
        final FileRecognition keys = FileRecognition.extensions("csv").sniff(4, head -> head.text().equals("key,"));

        assertThat(keys.sniffBytes()).isEqualTo(4);
        assertThat(keys.matches(FileHead.of("a.csv", bytes("key,en\n"), 4))).isTrue();
        assertThat(keys.matches(FileHead.of("a.csv", bytes("id,name\n"), 4))).isFalse();
        assertThat(FileRecognition.extensions("csv").sniff(head -> true).sniffBytes())
                .isEqualTo(FileRecognition.DEFAULT_SNIFF_BYTES);
        assertThat(keys.sniff(head -> false).matches(FileHead.of("a.csv", bytes("key,"), 4))).isFalse();
        assertThat(keys.toString()).isEqualTo("FileRecognition[extensions csv, sniff 4 bytes]");
    }

    @Test
    @DisplayName("the sniff budget runs from 1 to the maximum")
    void boundsTheBudget() {
        final FileRecognition csv = FileRecognition.extensions("csv");

        assertThat(csv.sniff(FileRecognition.MAX_SNIFF_BYTES, head -> true).sniffBytes()).isEqualTo(65_536);
        assertThat(csv.sniff(1, head -> true).sniffBytes()).isEqualTo(1);
        assertThatThrownBy(() -> csv.sniff(0, head -> true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> csv.sniff(FileRecognition.MAX_SNIFF_BYTES + 1, head -> true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a predicate that throws counts as not recognized")
    void takesAThrowingPredicateForNo() {
        final FileRecognition sniffing = FileRecognition.extensions("csv").sniff(head -> {
            throw new IllegalStateException("surprise");
        });
        final FileRecognition member = FileRecognition.directoryOf(path -> {
            throw new IllegalStateException("surprise");
        });

        assertThat(sniffing.matches(head("a.csv", "key"))).isFalse();
        assertThat(member.matches(List.of(head("en.yaml", "")))).isFalse();
    }

    @Test
    @DisplayName("a directory needs at least one file and every file must pass the member test and the sniff")
    void matchesDirectories() {
        final FileRecognition yaml = FileRecognition.directoryOf(path -> path.matches("[a-z]{2}\\.yaml"))
                .sniff(head -> !head.text().startsWith("#!"));

        assertThat(yaml.isDirectory()).isTrue();
        assertThat(yaml.extensions()).isEmpty();
        assertThat(yaml.matches(List.of(head("en.yaml", "a: b"), head("de.yaml", "a: c")))).isTrue();
        assertThat(yaml.matches(List.of(head("en.yaml", "a: b"), head("notes.txt", "")))).isFalse();
        assertThat(yaml.matches(List.of(head("en.yaml", "#!/bin/sh")))).isFalse();
        assertThat(yaml.matches(List.of())).isFalse();
        assertThat(yaml.matches(head("en.yaml", ""))).isFalse();
        assertThat(yaml.toString()).isEqualTo("FileRecognition[directory, sniff 4096 bytes]");
    }

    @Test
    @DisplayName("a head keeps its budget, skips a byte order mark, cuts its first line and never shows content")
    void keepsAHead() {
        final FileHead head = FileHead.of("texts/de.yaml", bytes("﻿key: Hallo\r\nnext: x"), 9);

        assertThat(head.path()).isEqualTo("texts/de.yaml");
        assertThat(head.name()).isEqualTo("de.yaml");
        assertThat(head.size()).isEqualTo(22);
        assertThat(head.bytes()).hasSize(9);
        assertThat(head.text()).isEqualTo("key: H");
        assertThat(head.isComplete()).isFalse();
        assertThat(head.toString()).isEqualTo("FileHead[texts/de.yaml, 9 of 22 bytes]");
        assertThat(FileHead.of("a", bytes("one\rtwo"), 100).firstLine()).isEqualTo("one");
        assertThat(FileHead.of("a", bytes("one\ntwo"), 100).firstLine()).isEqualTo("one");
        assertThat(FileHead.of("a", bytes("one"), 100).firstLine()).isEqualTo("one");
        assertThat(FileHead.of("a", bytes("one"), 100).isComplete()).isTrue();
        assertThat(FileHead.of("a", bytes("é"), 1).text()).isEqualTo("�");
    }

    @Test
    @DisplayName("a head of a file read only in part keeps the file's size and its budget, and refuses a head that "
            + "does not fit")
    void keepsAHeadReadInPart() {
        final FileHead head = FileHead.of("art/sheet.png", 40_000_000L, bytes("PNG header and more"), 3);

        assertThat(head.size()).isEqualTo(40_000_000L);
        assertThat(head.bytes()).containsExactly('P', 'N', 'G');
        assertThat(head.isComplete()).isFalse();
        assertThat(head.toString()).isEqualTo("FileHead[art/sheet.png, 3 of 40000000 bytes]");
        assertThat(FileHead.of("a", 3, bytes("abc"), 100).isComplete()).isTrue();
        assertThatThrownBy(() -> FileHead.of("a", 2, bytes("abc"), 100))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FileHead.of("a", 10, bytes("ab"), 5)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FileHead.of(" ", 3, bytes("abc"), 3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FileHead.of("a", 3, bytes("abc"), FileRecognition.MAX_SNIFF_BYTES + 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FileHead.of("a", 3, null, 3)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a head copies its bytes and refuses a blank path, null and a budget out of range")
    void guardsAHead() {
        final byte[] content = bytes("abc");
        final FileHead head = FileHead.of("a", content, 3);
        content[0] = 'x';
        head.bytes()[1] = 'x';

        assertThat(head.text()).isEqualTo("abc");
        assertThatThrownBy(() -> FileHead.of(" ", content, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FileHead.of("a", content, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FileHead.of("a", content, FileRecognition.MAX_SNIFF_BYTES + 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FileHead.of(null, content, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FileHead.of("a", null, 1)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a one-file shape takes its extension from the declared path and accepts only that one file")
    void checksAOneFileShape() {
        final ExportShape csv = ExportShape.file("data/translations.csv");

        assertThat(csv.isFile()).isTrue();
        assertThat(csv.path()).contains("data/translations.csv");
        assertThat(csv.extension()).isEqualTo(".csv");
        assertThat(ExportShape.file("README").extension()).isEmpty();
        assertThat(ExportShape.file(".hidden").extension()).isEmpty();
        assertThat(csv.problemWith(FileSet.builder().text("data/translations.csv", "").build())).isNull();
        assertThat(csv.problemWith(FileSet.empty())).isEqualTo("wrote no file, but declares one file, "
                + "data/translations.csv");
        assertThat(csv.problemWith(FileSet.builder().text("other.csv", "").build()))
                .isEqualTo("wrote the file other.csv, but declares one file, data/translations.csv");
        assertThat(csv.problemWith(FileSet.builder().text("a", "").text("b", "").text("c", "").text("d", "")
                .text("e", "").text("f", "").build())).isEqualTo("wrote 6 files (a, b, c, d, e, ...), but declares "
                + "one file, data/translations.csv");
        assertThat(csv).isEqualTo(ExportShape.file("data/translations.csv")).hasSameHashCodeAs(
                ExportShape.file("data/translations.csv")).isNotEqualTo(ExportShape.directory());
        assertThat(csv.toString()).isEqualTo("ExportShape.file(data/translations.csv)");
    }

    @Test
    @DisplayName("a directory shape takes any files, and an invalid one-file path is refused")
    void checksADirectoryShape() {
        final ExportShape directory = ExportShape.directory();

        assertThat(directory.isFile()).isFalse();
        assertThat(directory.path()).isEmpty();
        assertThat(directory.extension()).isEmpty();
        assertThat(directory.problemWith(FileSet.empty())).isNull();
        assertThat(directory.problemWith(FileSet.builder().text("en.yaml", "").build())).isNull();
        assertThat(directory.toString()).isEqualTo("ExportShape.directory()");
        assertThatThrownBy(() -> ExportShape.file("../x.csv")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid path \"../x.csv\"");
        assertThatThrownBy(() -> ExportShape.file(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> directory.problemWith(null)).isInstanceOf(NullPointerException.class);
    }

    @FuzzTest(maxDuration = "20s")
    void recognizingNeverThrows(@NotNull final byte[] data) {
        final FileHead head = FileHead.of("fuzz.csv", data, Math.min(data.length, 64));
        final FileRecognition recognition = FileRecognition.extensions("csv")
                .sniff(64, file -> file.firstLine().startsWith("key"));

        assertThat(recognition.matches(head)).isEqualTo(head.firstLine().startsWith("key"));
        assertThat(head.text().length()).isLessThanOrEqualTo(64);
    }

    /**
     * Returns a head of a UTF-8 text with the default budget.
     *
     * @param path the path
     * @param text the content
     * @return the head
     */
    @NotNull
    private static FileHead head(@NotNull final String path, @NotNull final String text) {
        return FileHead.of(path, bytes(text), FileRecognition.DEFAULT_SNIFF_BYTES);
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
}
