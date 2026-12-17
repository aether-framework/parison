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

package de.splatgames.parison.module.api.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the declaration of export shapes and file recognition, and the module tester's checks of them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class RecognitionDeclarationTest {

    /**
     * The module id of the test modules.
     */
    private static final ModuleId ID = ModuleId.of("acme.lines");

    /**
     * The document type of the test modules.
     */
    private static final DocumentType<Lines> LINES = DocumentType.of(ID, "lines", Lines.class);

    @Test
    @DisplayName("the tester finds every format that recognizes a file or a directory, in declaration order")
    void recognizes() {
        final ModuleTester tester = ModuleTester.of(Fine.class);

        assertThat(tester.recognize("docs/Harbor.TXT", bytes("one\ntwo"))).extracting(ModuleTester.Recognized::format)
                .containsExactly("text");
        assertThat(tester.recognize("run.txt", bytes("#!/bin/sh"))).isEmpty();
        assertThat(tester.recognize("Harbor.md", bytes("one"))).isEmpty();
        assertThat(tester.recognizeDirectory(Map.of("a.txt", bytes("one"), "b.txt", bytes("two"))))
                .extracting(Object::toString).containsExactly("acme.lines:lines folder");
        assertThat(tester.recognizeDirectory(Map.of("a.txt", bytes("one"), "b.png", bytes("x")))).isEmpty();
        assertThat(tester.recognizeDirectory(Map.of())).isEmpty();
    }

    @Test
    @DisplayName("the tester reads a file at the format's declared path, and a directory at its own paths")
    void readsNewDocuments() {
        final ModuleTester tester = ModuleTester.of(Fine.class);

        assertThat(tester.importFile(LINES, "Harbor.txt", bytes("one\ntwo")).lines()).containsExactly("new", "one",
                "two");
        assertThat(tester.importDirectory(LINES, Map.of("b.txt", bytes("two"), "a.txt", bytes("one"))).lines())
                .containsExactly("a.txt: one", "b.txt: two");
    }

    @Test
    @DisplayName("the tester names what it cannot recognize or read")
    void failsClearly() {
        final ModuleTester tester = ModuleTester.of(Fine.class);

        assertThatThrownBy(() -> tester.importFile(LINES, "Harbor.md", bytes("one")))
                .isInstanceOf(AssertionError.class)
                .hasMessage("No format of acme.lines:lines recognizes the file Harbor.md; formats that recognize it: "
                        + "none");
        assertThatThrownBy(() -> tester.importFile(LINES, "bad.txt", bytes("bad")))
                .isInstanceOf(AssertionError.class)
                .hasMessage("The format text of acme.lines:lines recognizes bad.txt but cannot read it: lines.txt: "
                        + "the word bad");
        assertThatThrownBy(() -> tester.importDirectory(LINES, Map.of("a.png", bytes("x"))))
                .isInstanceOf(AssertionError.class).hasMessageStartingWith("No format of acme.lines:lines recognizes "
                        + "the directory");
        assertThatThrownBy(() -> tester.importFile(DocumentType.of(ID, "other", Lines.class), "a.txt", bytes("a")))
                .isInstanceOf(AssertionError.class).hasMessageEndingWith("declares no document type acme.lines:other");
    }

    @Test
    @DisplayName("the tester checks written files against the declared shape")
    void checksTheShape() {
        final ModuleTester tester = ModuleTester.of(Fine.class);

        assertThat(tester.export(LINES, "text", new Lines(List.of("a"))).paths()).containsExactly("lines.txt");
        assertThat(tester.export(LINES, "folder", new Lines(List.of())).paths()).isEmpty();
        assertThatThrownBy(() -> tester.export(LINES, "text", new Lines(List.of("elsewhere"))))
                .isInstanceOf(AssertionError.class)
                .hasMessage("The format text of acme.lines:lines wrote the file other.txt, but declares one file, "
                        + "lines.txt; declare the shape it really has, or write the declared file");
        assertThatThrownBy(() -> tester.export(LINES, "csv", new Lines(List.of())))
                .isInstanceOf(AssertionError.class).hasMessage("Document type acme.lines:lines has no format csv");
    }

    @Test
    @DisplayName("a recognition needs a readable format of the fitting shape")
    void checksTheDeclaration() {
        assertThatThrownBy(() -> ModuleTester.of(Broken.class).definition()).isInstanceOf(AssertionError.class)
                .hasMessageContaining("Format unreadable of document type acme.lines:lines recognizes files but "
                        + "cannot read them; return true from canRead() and implement read, or return no recognition")
                .hasMessageContaining("Format one-file of document type acme.lines:lines writes one file but "
                        + "recognizes directories; use FileRecognition.extensions(...) for a one-file format")
                .hasMessageContaining("Format many-files of document type acme.lines:lines writes a directory but "
                        + "recognizes single files; declare shape() ExportShape.file(...) if it always writes one "
                        + "file, or use FileRecognition.directoryOf(...)");
    }

    @Test
    @DisplayName("a format without a declaration is a directory that recognizes nothing and reads new as it reads")
    void hasDefaults() {
        final DocumentFormat<Lines> plain = new Plain("plain", ExportShape.file("lines.txt"), null, false);

        assertThat(new BareFormat().shape()).isEqualTo(ExportShape.directory());
        assertThat(new BareFormat().recognition()).isEmpty();
        assertThat(new BareFormat().readNew(FileSet.empty(), new Lines(List.of())).isError()).isTrue();
        assertThat(plain.readNew(FileSet.empty(), new Lines(List.of())).isError()).isTrue();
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
     * Declares the identity and the lines type.
     *
     * @param module the specification
     * @return the type's specification
     */
    @NotNull
    private static DocumentSpec<Lines> lines(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Lines");
        return module.document(LINES).data(new DataVersion(1), TestBootstraps.schemas(LINES.typeReference(), 1))
                .initial(() -> new Lines(List.of("new")));
    }

    /**
     * The content of the test documents.
     *
     * @param lines the lines
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Lines(@NotNull @Unmodifiable List<String> lines) {

        /**
         * Copies the lines.
         *
         * @throws NullPointerException if {@code lines} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Lines {
            lines = List.copyOf(lines);
        }
    }

    /**
     * A module with a one-file text format and a directory format, both recognizing their files.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Fine implements ParisonModule {

        /**
         * Creates the module.
         */
        public Fine() {
        }

        /**
         * Declares the two formats.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            lines(module)
                    .format(new Plain("text", ExportShape.file("lines.txt"), FileRecognition.extensions("txt")
                            .sniff(head -> !head.text().startsWith("#!")), true))
                    .format(new Plain("folder", ExportShape.directory(),
                            FileRecognition.directoryOf(path -> path.endsWith(".txt")), true));
        }
    }

    /**
     * A module whose recognitions break the rules.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Broken implements ParisonModule {

        /**
         * Creates the module.
         */
        public Broken() {
        }

        /**
         * Declares three broken formats.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            lines(module)
                    .format(new Plain("unreadable", ExportShape.file("a.txt"), FileRecognition.extensions("txt"),
                            false))
                    .format(new Plain("one-file", ExportShape.file("b.txt"), FileRecognition.directoryOf(
                            path -> true), true))
                    .format(new Plain("many-files", ExportShape.directory(), FileRecognition.extensions("txt"),
                            true));
        }
    }

    /**
     * A format that declares only a name and writes nothing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BareFormat implements DocumentFormat<Lines> {

        /**
         * Returns the name.
         *
         * @return {@code bare}
         */
        @NotNull
        @Override
        public String name() {
            return "bare";
        }

        /**
         * Returns the display name.
         *
         * @return {@code Bare}
         */
        @NotNull
        @Override
        public String displayName() {
            return "Bare";
        }

        /**
         * Writes nothing.
         *
         * @param content the content
         * @return no files
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final Lines content) {
            return FileSet.empty();
        }
    }

    /**
     * A text format with a chosen shape and recognition.
     *
     * <p>As a one-file format it writes the lines into its file, or into {@code other.txt} when the first line is
     * {@code elsewhere}, and reads them after the current ones, refusing the word {@code bad}. As a directory format
     * it writes nothing and reads every file as {@code <path>: <text>} in path order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Plain implements DocumentFormat<Lines> {

        /**
         * The name.
         */
        @NotNull
        private final String name;

        /**
         * The shape.
         */
        @NotNull
        private final ExportShape shape;

        /**
         * The recognition, or {@code null}.
         */
        @Nullable
        private final FileRecognition recognition;

        /**
         * Whether the format reads.
         */
        private final boolean readable;

        /**
         * Creates the format.
         *
         * @param name        the name
         * @param shape       the shape
         * @param recognition the recognition, or {@code null}
         * @param readable    whether it reads
         */
        Plain(@NotNull final String name,
              @NotNull final ExportShape shape,
              @Nullable final FileRecognition recognition,
              final boolean readable) {
            this.name = name;
            this.shape = shape;
            this.recognition = recognition;
            this.readable = readable;
        }

        /**
         * Returns the name.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String name() {
            return this.name;
        }

        /**
         * Returns the display name.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String displayName() {
            return this.name;
        }

        /**
         * Returns the shape.
         *
         * @return the shape
         */
        @NotNull
        @Override
        public ExportShape shape() {
            return this.shape;
        }

        /**
         * Returns the recognition.
         *
         * @return the recognition, if any
         */
        @NotNull
        @Override
        public Optional<FileRecognition> recognition() {
            return Optional.ofNullable(this.recognition);
        }

        /**
         * Tells whether the format reads.
         *
         * @return as created
         */
        @Override
        public boolean canRead() {
            return this.readable;
        }

        /**
         * Writes the lines.
         *
         * @param content the content
         * @return the file, or nothing for a directory
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final Lines content) {
            if (!this.shape.isFile()) {
                return FileSet.empty();
            }
            final String path = !content.lines().isEmpty() && content.lines().getFirst().equals("elsewhere")
                    ? "other.txt" : this.shape.path().orElseThrow();
            return FileSet.builder().text(path, String.join("\n", content.lines())).build();
        }

        /**
         * Reads the files after the current lines.
         *
         * @param files   the files
         * @param current the current content
         * @return the content, or an error for the word {@code bad}
         */
        @NotNull
        @Override
        public DataResult<Lines> read(@NotNull final FileSet files, @NotNull final Lines current) {
            if (!this.shape.isFile()) {
                final List<String> read = new ArrayList<>();
                files.paths().stream().sorted().forEach(path -> read.add(path + ": " + files.text(path)));
                return DataResult.success(new Lines(read));
            }
            final String text = files.text(this.shape.path().orElseThrow());
            if (text == null || text.contains("bad")) {
                return DataResult.error("lines.txt: the word bad");
            }
            final List<String> lines = new ArrayList<>(current.lines());
            lines.addAll(List.of(text.split("\n", -1)));
            return DataResult.success(new Lines(lines));
        }
    }
}
