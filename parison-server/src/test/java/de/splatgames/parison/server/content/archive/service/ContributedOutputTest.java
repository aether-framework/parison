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

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks what an export holds a contributed format to: the files it may write, and the part of the project it may
 * read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContributedOutputTest {

    @Test
    @DisplayName("what a contributed format wrote is refused when it is nothing, too many files or bytes, or another "
            + "shape")
    void checksContributedOutput() {
        final ContributedFormat<Object> contributed = ContributedFormat.of(DocumentType.of(ModuleId.of("acme.maps"),
                "map", Object.class), new DataVersion(1), ModuleId.of("acme.npc"), new OneFile());
        final FileSet.Builder many = FileSet.builder();
        for (int index = 0; index <= ArchiveService.MAX_CONTRIBUTED_FILES; index++) {
            many.text("f" + index + ".txt", "");
        }

        assertThat(ArchiveService.contributedProblem(contributed, null, 1024)).isEqualTo("returned no file set");
        assertThat(ArchiveService.contributedProblem(contributed, many.build(), 1024))
                .isEqualTo("wrote 10001 files, more than the 10000 a format may write");
        assertThat(ArchiveService.contributedProblem(contributed, FileSet.builder().text("other.txt", "x").build(),
                1024))
                .isEqualTo("wrote the file other.txt, but declares one file, fickle.txt");
        assertThat(ArchiveService.contributedProblem(contributed, FileSet.builder().text("fickle.txt", "x").build(),
                1024)).isNull();
        assertThat(ArchiveService.contributedProblem(contributed, FileSet.builder().add("fickle.txt", new byte[1025])
                .build(), 1024)).isEqualTo("wrote 1025 bytes, more than the 1024 a format may write");
    }

    @Test
    @DisplayName("a contributed format's view of the project shows only the types of the modules it may read")
    void contributedFormatsReadOnlyTheirModules() {
        final DocumentType<Object> map = DocumentType.of(ModuleId.of("acme.maps"), "map", Object.class);
        final DocumentType<Object> cast = DocumentType.of(ModuleId.of("acme.npc"), "cast", Object.class);
        final DocumentType<Object> quest = DocumentType.of(ModuleId.of("acme.quests"), "quest", Object.class);
        final ProjectDocuments all = ProjectDocuments.of(List.of(new ProjectDocument<>(map, "1", "Harbor", "m"),
                new ProjectDocument<>(cast, "2", "Crew", "c"), new ProjectDocument<>(quest, "3", "Hunt", "q")));

        final ProjectDocuments own = new ArchiveService.OwnDocuments(all, Set.of(map.module(), cast.module()));

        assertThat(own.documents(map)).extracting(ProjectDocument::name).containsExactly("Harbor");
        assertThat(own.documents(cast)).extracting(ProjectDocument::name).containsExactly("Crew");
        assertThat(own.documents(quest)).isEmpty();
        assertThat(own.getClass().getRecordComponents()).isNull();
    }

    /**
     * A format that declares the one file {@code fickle.txt}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OneFile implements DocumentFormat<Object> {

        /**
         * Creates the format.
         */
        OneFile() {
        }

        /**
         * Returns the name.
         *
         * @return {@code fickle}
         */
        @NotNull
        @Override
        public String name() {
            return "fickle";
        }

        /**
         * Returns the display name.
         *
         * @return {@code Fickle}
         */
        @NotNull
        @Override
        public String displayName() {
            return "Fickle";
        }

        /**
         * Declares one file.
         *
         * @return the shape of {@code fickle.txt}
         */
        @NotNull
        @Override
        public ExportShape shape() {
            return ExportShape.file("fickle.txt");
        }

        /**
         * Writes nothing.
         *
         * @param content the content
         * @return no files
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final Object content) {
            return FileSet.empty();
        }
    }
}
