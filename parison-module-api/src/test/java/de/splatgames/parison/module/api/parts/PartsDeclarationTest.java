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

package de.splatgames.parison.module.api.parts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the declaration of document types stored in parts and the checks {@link ModuleDefinition} applies to it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class PartsDeclarationTest {

    /**
     * The id of the modules declared in the tests.
     */
    private static final ModuleId ID = ModuleId.of("acme.boards");

    /**
     * The board document type.
     */
    private static final DocumentType<Notes> BOARD = DocumentType.of(ID, "board", Notes.class);

    /**
     * The kind of the board's parts.
     */
    private static final PartKind<Notes> PAGES = PartKind.of("pages", Notes.class);

    /**
     * A declaration that keeps the whole board as one part.
     */
    private static final DocumentParts<Notes, Notes> PARTS = DocumentParts.<Notes, Notes>of(Notes.class,
            notes -> PartedContent.builder(notes).build(), PartedContent::head).withKind(PAGES);

    @Test
    @DisplayName("a type stored in parts gets the whole codec and says so")
    void storedInParts() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> declare(module, board -> board
                .parts(PARTS)));

        final DocumentDefinition<Notes> board = definition.document(BOARD).orElseThrow();
        assertThat(board.storedInParts()).isTrue();
        assertThat(board.requireParts()).isSameAs(PARTS);
        assertThat(board.codec().encodeStart(JsonNodeOps.INSTANCE,
                new Notes(List.of("a"))).result().orElseThrow().toString())
                .isEqualTo("{\"head\":{\"lines\":[\"a\"]},\"parts\":{}}");
    }

    @Test
    @DisplayName("a type stored whole says so and refuses to hand out parts")
    void storedWhole() {
        final DocumentDefinition<Notes> board = ModuleDefinition.of(module -> declare(module, spec -> {
        })).document(BOARD).orElseThrow();

        assertThat(board.storedInParts()).isFalse();
        assertThatThrownBy(board::requireParts).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("stored whole");
    }

    @Test
    @DisplayName("parts declared twice, without kinds, or with a codec, progress, work or languages are problems")
    void refusesConflicts() {
        assertProblem(board -> board.parts(PARTS).parts(PARTS), "declares its parts 2 times");
        assertProblem(board -> board.parts(DocumentParts.<Notes, Notes>of(Notes.class,
                notes -> PartedContent.builder(notes).build(), PartedContent::head)), "adds no part kind");
        assertProblem(board -> board.parts(PARTS).codec(PARTS.wholeCodec()), "declares a codec");
        assertProblem(board -> board.parts(PARTS).progress(notes -> List.of()), "progress or work");
        assertProblem(board -> board.parts(PARTS).languages(notes -> List.of(), (notes, languages) -> notes),
                "declares languages");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> declare(module, board -> board.parts(null))))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("fixes may be registered under a part kind's type reference, never under another")
    void partFixes() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Boards");
            module.document(BOARD).data(new DataVersion(2), TestBootstraps.schemas(PAGES.typeReference(BOARD), 1, 2))
                    .initial(() -> new Notes(List.of())).parts(PARTS);
        });

        assertThat(definition.document(BOARD).orElseThrow().storedInParts()).isTrue();
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Boards");
            module.document(BOARD).data(new DataVersion(2), TestBootstraps.schemas(
                    new TypeReference("acme.boards:board/rows"), 1, 2))
                    .initial(() -> new Notes(List.of())).parts(PARTS);
        })).isInstanceOf(ModuleDefinitionException.class).hasMessageContaining("a part kind's typeReference");
    }

    /**
     * Declares the module with the board, letting a test add to the board's declaration.
     *
     * @param module the specification
     * @param more   adds to the board's declaration
     */
    private static void declare(@NotNull final ModuleSpec module, @NotNull final Consumer<DocumentSpec<Notes>> more) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Boards");
        final DocumentSpec<Notes> board = module.document(BOARD)
                .data(new DataVersion(1), TestBootstraps.schemas(BOARD.typeReference(), 1))
                .initial(() -> new Notes(List.of()));
        more.accept(board);
    }

    /**
     * Checks that a declaration fails with a problem.
     *
     * @param more    adds to the board's declaration
     * @param problem a text the problem contains
     */
    private static void assertProblem(@NotNull final Consumer<DocumentSpec<Notes>> more,
                                      @NotNull final String problem) {
        assertThatThrownBy(() -> ModuleDefinition.of(module -> declare(module, more)))
                .isInstanceOf(ModuleDefinitionException.class).hasMessageContaining(problem);
    }
}
