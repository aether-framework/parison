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

package de.splatgames.parison.module.api.format.view;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.version.SemanticVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that export views carry a major in their reference and a full version in their declaration, as services do.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportViewVersionsTest {

    /**
     * The module of the tests.
     */
    private static final ModuleId ID = ModuleId.of("acme.notes");

    /**
     * The document type of the tests.
     */
    private static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    /**
     * A mapper that maps every document to empty notes.
     */
    private static final ExportViewMapper<Notes, Notes> EMPTY = (document, context) -> Notes.empty();

    @Test
    @DisplayName("a reference is of major 1 unless it names another, and the major is part of its identity")
    void referenceCarriesMajor() {
        final ExportViewRef<Notes, Notes> first = ExportViewRef.of(NOTES, "flat", Notes.class);
        final ExportViewRef<Notes, Notes> second = ExportViewRef.of(NOTES, "flat", 2, Notes.class);

        assertThat(first.major()).isEqualTo(1);
        assertThat(second.major()).isEqualTo(2);
        assertThat(first).isEqualTo(ExportViewRef.of(NOTES, "flat", 1, Notes.class)).isNotEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(ExportViewRef.of(NOTES, "flat", 1, Notes.class).hashCode());
        assertThat(first.id()).isEqualTo("acme.notes:notes/flat");
        assertThat(second.toString()).isEqualTo("acme.notes:notes/flat@2");
        assertThatThrownBy(() -> ExportViewRef.of(NOTES, "flat", 0, Notes.class))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("major");
    }

    @Test
    @DisplayName("a declaration takes MAJOR.MINOR or MAJOR.MINOR.PATCH of the reference's major and nothing else")
    void declarationChecksVersion() {
        final ExportViewRef<Notes, Notes> flat = ExportViewRef.of(NOTES, "flat", Notes.class);

        assertThat(ExportViewDefinition.of(flat, "1.2", EMPTY).version()).isEqualTo(SemanticVersion.of(1, 2, 0));
        assertThat(ExportViewDefinition.of(flat, "1.2.3", EMPTY).version()).isEqualTo(SemanticVersion.of(1, 2, 3));
        assertThatThrownBy(() -> ExportViewDefinition.of(flat, "2.0", EMPTY))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("its major, 1");
        assertThatThrownBy(() -> ExportViewDefinition.of(flat, "one", EMPTY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExportViewDefinition.of(flat, "1", EMPTY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExportViewDefinition.of(flat, "1.0.0-rc.1", EMPTY))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("pre-release");
    }

    @Test
    @DisplayName("a document type records its views with their versions, and its presence shows them to integrations")
    void documentRecordsViewVersions() {
        final ExportViewRef<Notes, Notes> flat = ExportViewRef.of(NOTES, "flat", Notes.class);
        final ExportViewRef<Notes, Notes> lines = ExportViewRef.of(NOTES, "lines", 3, Notes.class);
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Notes");
            module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                    .initial(Notes::empty).exportView(flat, "1.1", EMPTY).exportView(lines, "3.0", EMPTY);
        });

        final DocumentDefinition<Notes> notes = definition.document(NOTES).orElseThrow();
        assertThat(notes.exportViews()).extracting(ExportViewDefinition::version)
                .containsExactly(SemanticVersion.of(1, 1, 0), SemanticVersion.of(3, 0, 0));
        assertThat(notes.exportView(flat)).hasValueSatisfying(view -> assertThat(view.mapper()).isSameAs(EMPTY));
        assertThat(notes.exportView(ExportViewRef.of(NOTES, "flat", 2, Notes.class))).isEmpty();
        assertThat(ModulePresence.of(definition).document("notes").orElseThrow().views()).containsExactly(
                new ModulePresence.View(flat, SemanticVersion.of(1, 1, 0)),
                new ModulePresence.View(lines, SemanticVersion.of(3, 0, 0)));
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Notes");
            module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                    .initial(Notes::empty).exportView(flat, "2.1", EMPTY);
        })).isInstanceOf(IllegalArgumentException.class);
    }
}
