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

package de.splatgames.parison.server.content.archive.service.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.view.ContributedViewFormat;
import de.splatgames.parison.module.api.format.view.ExportViewDefinition;
import de.splatgames.parison.module.api.format.view.ExportViewMapper;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.format.view.ViewFormat;
import de.splatgames.parison.module.api.version.VersionRange;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that an export maps a document once per view and hands the view to every format of it, and how mapping
 * failures, refusals and misbehaving formats end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentViewsTest {

    /**
     * The host module.
     */
    private static final ModuleId HOST = ModuleId.of("acme.cards");

    /**
     * The contributing module.
     */
    private static final ModuleId PRINTER = ModuleId.of("acme.print");

    /**
     * The host's document type.
     */
    private static final DocumentType<Card> CARD = DocumentType.of(HOST, "card", Card.class);

    /**
     * The host's export view.
     */
    private static final ExportViewRef<Card, Face> FACE = ExportViewRef.of(CARD, "face", Face.class);

    /**
     * The document every test exports.
     */
    private static final ProjectDocument<Card> DOCUMENT = new ProjectDocument<>(CARD, "doc-1", "Ada",
            new Card("ada", "Ada Lovelace"));

    @Test
    @DisplayName("maps a document once and hands the same view to every format of it")
    void mapsOncePerDocument() {
        final AtomicInteger calls = new AtomicInteger();
        final ExportViewDefinition<Card, Face> view = ExportViewDefinition.of(FACE, "1.1", (document, context) -> {
            calls.incrementAndGet();
            return new Face(document.content().key(), document.content().title());
        });
        final List<Face> seen = new ArrayList<>();
        final ViewedFormat keys = viewed(view, new FaceFormat("keys", "keys.txt", face -> {
            seen.add(face);
            return FileSet.builder().text("keys.txt", face.key()).build();
        }));
        final ViewedFormat titles = viewed(view, new FaceFormat("titles", "titles.txt", face -> {
            seen.add(face);
            return FileSet.builder().text("titles.txt", face.title()).build();
        }));
        final DocumentViews views = DocumentViews.of(DOCUMENT, FormatContext.empty());

        assertThat(views.refusal(keys)).isNull();
        assertThat(views.write(keys, FormatContext.empty()).text("keys.txt")).isEqualTo("ada");
        assertThat(views.write(titles, FormatContext.empty()).text("titles.txt")).isEqualTo("Ada Lovelace");
        assertThat(calls).hasValue(1);
        assertThat(seen).hasSize(2);
        assertThat(seen.get(0)).isSameAs(seen.get(1));
        assertThat(keys.name()).isEqualTo("keys");
        assertThat(keys.contributor()).isEqualTo(PRINTER);
        assertThat(keys.shape()).isEqualTo(ExportShape.file("keys.txt"));
        assertThat(keys.id()).isEqualTo("acme.cards:card/face/keys");
    }

    @Test
    @DisplayName("a mapping that fails or returns nothing fails every format of the view, blamed on the host, once")
    void mappingFailureIsKeptAndBlamedOnHost() {
        final AtomicInteger calls = new AtomicInteger();
        final ExportViewDefinition<Card, Face> broken = ExportViewDefinition.of(FACE, "1.0", (document, context) -> {
            calls.incrementAndGet();
            throw new IllegalStateException("no face today");
        });
        final ViewedFormat keys = viewed(broken, new FaceFormat("keys", "keys.txt",
                face -> FileSet.builder().text("keys.txt", face.key()).build()));
        final DocumentViews views = DocumentViews.of(DOCUMENT, FormatContext.empty());

        assertThatThrownBy(() -> views.write(keys, FormatContext.empty())).isInstanceOf(ViewMappingException.class)
                .hasMessageContaining("acme.cards").hasMessageContaining("acme.cards:card/face")
                .hasMessageContaining("no face today")
                .satisfies(failure -> assertThat(((ViewMappingException) failure).host()).isEqualTo(HOST));
        assertThatThrownBy(() -> views.refusal(keys)).isInstanceOf(ViewMappingException.class);
        assertThat(calls).hasValue(1);

        final ExportViewMapper<Card, Face> nothing = (document, context) -> null;
        final ViewedFormat empty = viewed(ExportViewDefinition.of(FACE, "1.0", nothing), new FaceFormat("keys",
                "keys.txt", face -> FileSet.empty()));
        assertThatThrownBy(() -> DocumentViews.of(DOCUMENT, FormatContext.empty()).write(empty,
                FormatContext.empty())).isInstanceOf(ViewMappingException.class).hasMessageContaining("no view");
    }

    @Test
    @DisplayName("a format refuses the view, not the stored content; a refusal answer that throws counts as none")
    void refusalIsAskedOnTheView() {
        final ExportViewDefinition<Card, Face> view = ExportViewDefinition.of(FACE, "1.0",
                (document, context) -> new Face(document.content().key(), document.content().title()));
        final FaceFormat picky = new PickyFormat();
        final FaceFormat throwing = new ThrowingFormat();
        final DocumentViews views = DocumentViews.of(DOCUMENT, FormatContext.empty());

        assertThat(views.refusal(viewed(view, picky))).isNotNull().extracting(refusal -> refusal.reason().text())
                .isEqualTo("Cards of ada are not printed.");
        assertThat(views.refusal(viewed(view, throwing))).isNull();
    }

    @Test
    @DisplayName("names files outside the declared shape, too many files and too many bytes, and nothing else")
    void checksWhatAFormatWrote() {
        final ExportViewDefinition<Card, Face> view = ExportViewDefinition.of(FACE, "1.0",
                (document, context) -> new Face(document.content().key(), document.content().title()));
        final ViewedFormat format = viewed(view, new FaceFormat("keys", "keys.txt", face -> FileSet.empty()));

        assertThat(format.problem(FileSet.builder().text("keys.txt", "ada").build(), 10, 100)).isNull();
        assertThat(format.problem(FileSet.builder().text("other.txt", "ada").build(), 10, 100)).isNotNull();
        assertThat(format.problem(FileSet.builder().text("keys.txt", "ada").build(), 0, 100))
                .contains("more than the 0");
        assertThat(format.problem(FileSet.builder().text("keys.txt", "ada").build(), 10, 2))
                .contains("more than the 2");
        assertThat(format.problem(null, 10, 100)).isEqualTo("returned no file set");
    }

    /**
     * Makes a view format as the registry offers it.
     *
     * @param view   the view
     * @param format the format
     * @return the offered format
     */
    @NotNull
    private static ViewedFormat viewed(@NotNull final ExportViewDefinition<Card, Face> view,
                                       @NotNull final ViewFormat<Face> format) {
        return ViewedFormat.of(view, new ContributedViewFormat<>(PRINTER, FACE, VersionRange.parse("^1"), format));
    }

    /**
     * The stored content of a card.
     *
     * @param key   the key
     * @param title the title
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Card(@NotNull String key, @NotNull String title) {
    }

    /**
     * The export view of a card.
     *
     * @param key   the key
     * @param title the title
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Face(@NotNull String key, @NotNull String title) {
    }

    /**
     * A view format whose files a function makes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static class FaceFormat implements ViewFormat<Face> {

        /**
         * The format's name.
         */
        @NotNull
        private final String name;

        /**
         * The one file the format declares.
         */
        @NotNull
        private final String file;

        /**
         * Writes the files.
         */
        @NotNull
        private final Function<Face, FileSet> writer;

        /**
         * Creates the format.
         *
         * @param name   the name
         * @param file   the declared file
         * @param writer writes the files
         */
        FaceFormat(@NotNull final String name, @NotNull final String file,
                   @NotNull final Function<Face, FileSet> writer) {
            this.name = name;
            this.file = file;
            this.writer = writer;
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
         * @return the display name
         */
        @NotNull
        @Override
        public String displayName() {
            return this.name;
        }

        /**
         * Returns the shape: one file.
         *
         * @return the shape
         */
        @NotNull
        @Override
        public ExportShape shape() {
            return ExportShape.file(this.file);
        }

        /**
         * Writes a view.
         *
         * @param content the view
         * @return the files
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final Face content) {
            return this.writer.apply(content);
        }
    }

    /**
     * A view format that refuses every view.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PickyFormat extends FaceFormat {

        /**
         * Creates the format.
         */
        PickyFormat() {
            super("picky", "picky.txt", face -> FileSet.empty());
        }

        /**
         * Refuses every view.
         *
         * @param content the view
         * @return the refusal, naming the view's key
         */
        @NotNull
        @Override
        public Optional<FormatRefusal> refusal(@NotNull final Face content) {
            return Optional.of(FormatRefusal.of("Cards of " + content.key() + " are not printed.", Map.of()));
        }
    }

    /**
     * A view format whose refusal answer fails.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingFormat extends FaceFormat {

        /**
         * Creates the format.
         */
        ThrowingFormat() {
            super("throwing", "throwing.txt", face -> FileSet.empty());
        }

        /**
         * Fails to answer.
         *
         * @param content the view
         * @return never
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public Optional<FormatRefusal> refusal(@NotNull final Face content) {
            throw new IllegalStateException("cannot tell");
        }
    }
}
