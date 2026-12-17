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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import java.time.Instant;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that an export refuses a format whose files do not match the shape it declares.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportShapeCheckTest {

    /**
     * The document type of the test.
     */
    private static final DocumentType<Notes> NOTES = DocumentType.of(ModuleId.of("acme.notes"), "notes",
            Notes.class);

    /**
     * A document of the type.
     */
    private static final DocumentEntity DOCUMENT = new DocumentEntity(UUID.fromString(
            "019a0000-0000-7000-8000-000000000001"), UUID.fromString("019a0000-0000-7000-8000-000000000002"),
            "acme.notes", "notes", "Harbor", 1, "{}", Instant.parse("2026-11-29T00:00:00Z"));

    @Test
    @DisplayName("files that match the declared one file pass")
    void acceptsMatchingFiles() {
        assertThatCode(() -> ArchiveService.requireShape(NOTES, new OneFile(), DOCUMENT,
                FileSet.builder().text("notes.txt", "a").build())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a one-file format that writes two files fails the export with the format, the type and the way out")
    void refusesMismatches() {
        assertThatThrownBy(() -> ArchiveService.requireShape(NOTES, new OneFile(), DOCUMENT,
                FileSet.builder().text("en.txt", "a").text("de.txt", "b").build()))
                .isInstanceOfSatisfying(ApiException.class, problem -> {
                    assertThat(problem.type()).isEqualTo(ProblemType.FORMAT_MISMATCH);
                    assertThat(problem.getMessage()).isEqualTo("The format one-file of acme.notes:notes wrote 2 "
                            + "files (en.txt, de.txt), but declares one file, notes.txt for the document \"Harbor\", "
                            + "so the export would not know where to put its files. Export this type with another "
                            + "format or as \"none\" until the module acme.notes is fixed.");
                });
    }

    /**
     * The content of the test documents.
     *
     * @param text the text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Notes(@NotNull String text) {
    }

    /**
     * A format that declares the one file {@code notes.txt}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OneFile implements DocumentFormat<Notes> {

        /**
         * Returns the name.
         *
         * @return {@code one-file}
         */
        @NotNull
        @Override
        public String name() {
            return "one-file";
        }

        /**
         * Returns the display name.
         *
         * @return {@code One file}
         */
        @NotNull
        @Override
        public String displayName() {
            return "One file";
        }

        /**
         * Declares one file.
         *
         * @return {@code notes.txt}
         */
        @NotNull
        @Override
        public ExportShape shape() {
            return ExportShape.file("notes.txt");
        }

        /**
         * Writes the text.
         *
         * @param content the notes
         * @return the file
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final Notes content) {
            return FileSet.builder().text("notes.txt", content.text()).build();
        }
    }
}
