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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.fixture.maps.api.MapsApi;
import de.splatgames.parison.module.api.fixture.maps.api.SpawnKind;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link FormatContext}, {@link ProjectDocuments} and the context overload of
 * {@link DocumentFormat#write(Object, FormatContext)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FormatContextTest {

    /**
     * A document type of the contributing test module.
     */
    private static final DocumentType<String> CAST = DocumentType.of(ModuleId.of("acme.npc"), "cast", String.class);

    /**
     * A document type of another module.
     */
    private static final DocumentType<String> LOG = DocumentType.of(ModuleId.of("acme.quests"), "log", String.class);

    @Test
    @DisplayName("a format that ignores the context writes the same files with and without it")
    void defaultWriteIgnoresContext() {
        final DocumentFormat<String> plain = new PlainText();
        final FormatContext context = FormatContext.of(Extensions.from(List.of(Contributed.of(MapsApi.SPAWN_KINDS,
                ModuleId.of("acme.npc"), (SpawnKind) () -> "NPC"))), ProjectDocuments.none());

        assertThat(plain.write("Bram", context)).isEqualTo(plain.write("Bram"));
        assertThat(plain.write("Bram", FormatContext.empty())).isEqualTo(plain.write("Bram"));
        assertThat(context.extensions().of(MapsApi.SPAWN_KINDS)).hasSize(1);
        assertThat(FormatContext.empty().extensions().of(MapsApi.SPAWN_KINDS)).isEmpty();
    }

    @Test
    @DisplayName("project documents list one type, ordered by name and then id")
    void listsDocumentsOfOneType() {
        final ProjectDocument<String> bram = new ProjectDocument<>(CAST, "02", "Village", "Bram");
        final ProjectDocument<String> aiko = new ProjectDocument<>(CAST, "01", "Village", "Aiko");
        final ProjectDocument<String> castle = new ProjectDocument<>(CAST, "03", "Castle", "Kaede");
        final ProjectDocument<String> quest = new ProjectDocument<>(LOG, "04", "Main", "Find Bram");
        final ProjectDocuments documents = ProjectDocuments.of(List.of(bram, quest, aiko, castle));

        assertThat(documents.documents(CAST)).containsExactly(castle, aiko, bram);
        assertThat(documents.documents(LOG)).containsExactly(quest);
        assertThat(ProjectDocuments.none().documents(CAST)).isEmpty();
        assertThat(FormatContext.empty().project().documents(CAST)).isEmpty();
    }

    @Test
    @DisplayName("a project document holds content of its type, and nulls are refused")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void validatesDocuments() {
        assertThatThrownBy(() -> new ProjectDocument(CAST, "01", "Village", 7))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The content of document 01 is a java.lang.Integer, not a java.lang.String");
        assertThatThrownBy(() -> FormatContext.of(null, ProjectDocuments.none()))
                .isInstanceOf(NullPointerException.class).hasMessage("extensions");
        assertThatThrownBy(() -> ProjectDocuments.of(null)).isInstanceOf(NullPointerException.class);
    }

    /**
     * A format that writes the content as one text file and needs no context.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PlainText implements DocumentFormat<String> {

        /**
         * Creates the format.
         */
        PlainText() {
        }

        /**
         * Returns the name.
         *
         * @return {@code txt}
         */
        @NotNull
        @Override
        public String name() {
            return "txt";
        }

        /**
         * Returns the display name.
         *
         * @return {@code Text}
         */
        @NotNull
        @Override
        public String displayName() {
            return "Text";
        }

        /**
         * Writes the content into {@code content.txt}.
         *
         * @param content the content
         * @return the file
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final String content) {
            return FileSet.builder().text("content.txt", content).build();
        }
    }
}
