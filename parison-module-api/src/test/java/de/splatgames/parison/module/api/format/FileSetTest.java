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

import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the path rules, order and immutability of {@link FileSet}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FileSetTest {

    @Test
    @DisplayName("keeps files in insertion order and returns text and bytes")
    void keepsInsertionOrder() {
        final FileSet files = FileSet.builder().text("en.yaml", "a").text("de/strings.yaml", "ä").build();

        assertThat(files.paths()).containsExactly("en.yaml", "de/strings.yaml");
        assertThat(files.text("de/strings.yaml")).isEqualTo("ä");
        assertThat(files.bytes("de/strings.yaml")).containsExactly("ä".getBytes(StandardCharsets.UTF_8));
        assertThat(files.text("missing")).isNull();
        assertThat(files.bytes("missing")).isNull();
        assertThat(files.contains("en.yaml")).isTrue();
        assertThat(files.size()).isEqualTo(2);
        assertThat(files).hasToString("FileSet[en.yaml (1 bytes), de/strings.yaml (2 bytes)]");
    }

    @Test
    @DisplayName("copies bytes in and out")
    void copiesBytes() {
        final byte[] content = {1, 2};
        final FileSet files = FileSet.builder().add("a.bin", content).build();
        content[0] = 9;
        final byte[] read = files.bytes("a.bin");
        read[1] = 9;

        assertThat(files.bytes("a.bin")).containsExactly(1, 2);
    }

    @Test
    @DisplayName("is equal by paths, order and bytes")
    void equalsByContent() {
        final FileSet first = FileSet.builder().text("a", "1").text("b", "2").build();

        assertThat(first).isEqualTo(FileSet.builder().text("a", "1").text("b", "2").build())
                .hasSameHashCodeAs(FileSet.builder().text("a", "1").text("b", "2").build())
                .isNotEqualTo(FileSet.builder().text("b", "2").text("a", "1").build())
                .isNotEqualTo(FileSet.builder().text("a", "1").text("b", "3").build());
        assertThat(FileSet.builder().build()).isSameAs(FileSet.empty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/a", "a/", "a//b", "../a", "a/./b", "a b", "a\\b", "ä.yaml", "C:x"})
    @DisplayName("rejects paths that could escape their place or break on some file system")
    void rejectsUnsafePaths(@NotNull final String path) {
        assertThatThrownBy(() -> FileSet.builder().text(path, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Invalid path \"" + path + "\": ");
    }

    @Test
    @DisplayName("rejects a path longer than the maximum, twice the same path and paths differing only in case")
    void rejectsCollisions() {
        assertThat(FileSet.builder().text("a".repeat(255), "").build().size()).isEqualTo(1);
        assertThatThrownBy(() -> FileSet.builder().text("a".repeat(256), ""))
                .hasMessageEndingWith("the path is 256 characters long, the maximum is 255");
        assertThatThrownBy(() -> FileSet.builder().text("a.yaml", "").text("a.yaml", ""))
                .hasMessage("The path \"a.yaml\" is added twice");
        assertThatThrownBy(() -> FileSet.builder().text("en.yaml", "").text("EN.yaml", ""))
                .hasMessage("The paths \"en.yaml\" and \"EN.yaml\" differ only in letter case");
    }

    @Test
    @DisplayName("lets a builder grow after a build without changing the earlier set")
    void builderGrowsAfterBuild() {
        final FileSet.Builder builder = FileSet.builder().text("a", "1");
        final FileSet first = builder.build();
        final FileSet second = builder.text("b", "2").build();

        assertThat(first.paths()).containsExactly("a");
        assertThat(second.paths()).containsExactly("a", "b");
    }
}
