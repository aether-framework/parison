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
package de.splatgames.parison.server.platform.modules.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that module code reads the documents of the modules it depends on, through the same caps as its own, and
 * reads a parted document's head alone; and that it reads nothing of a module it does not depend on.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DependencyReadsTest {

    /**
     * A module that depends on the shelf.
     */
    private static final ModuleId READER = ModuleId.of("acme.reader");

    /**
     * A module that depends on nothing.
     */
    private static final ModuleId LONER = ModuleId.of("acme.loner");

    /**
     * The definitions: the shelf, its reader and a module on its own.
     */
    private static final ActiveDefinitions DEFINITIONS = new AgentContentFixtures.Fixed(List.of(
            ModuleDefinition.of(new ShelfModule()), ModuleDefinition.of(new Reader()),
            ModuleDefinition.of(new Loner())));

    /**
     * The project.
     */
    private static final UUID PROJECT = UUID.fromString("00000000-0000-7000-8000-000000000002");

    /**
     * The seeds of the random projects.
     */
    private static final int SEEDS = 200;

    @Test
    @DisplayName("a module reads itself and the visible modules it depends on, and no other")
    void readsItsDependencies() {
        final Set<ModuleId> all = Set.of(READER, LONER, ShelfModule.ID);

        assertThat(ModuleCallService.readable(DEFINITIONS, READER, all)).containsExactlyInAnyOrder(READER,
                ShelfModule.ID);
        assertThat(ModuleCallService.readable(DEFINITIONS, READER, Set.of(READER))).containsExactly(READER);
        assertThat(ModuleCallService.readable(DEFINITIONS, LONER, all)).containsExactly(LONER);
        assertThat(ModuleCallService.readable(DEFINITIONS, ShelfModule.ID, all)).containsExactly(ShelfModule.ID);
    }

    @Test
    @DisplayName("over random projects, a reader sees exactly the shelf's documents the actor may read, heads too")
    void dependencyReadsKeepTheCaps() {
        for (int seed = 0; seed < SEEDS; seed++) {
            final Random random = new Random(seed);
            final AgentContentFixtures.Memory memory = new AgentContentFixtures.Memory();
            final AgentContentFixtures.Access access = new AgentContentFixtures.Access();
            final ModuleAccess shelf = List.of(ModuleAccess.NONE, ModuleAccess.READ, ModuleAccess.CHANGE)
                    .get(random.nextInt(3));
            access.module(ShelfModule.ID, shelf).module(READER, ModuleAccess.CHANGE).module(LONER, ModuleAccess.CHANGE);
            final boolean visible = random.nextInt(4) > 0;
            final int count = 1 + random.nextInt(6);
            for (int index = 0; index < count; index++) {
                final UUID id = new UUID(seed, index);
                memory.add(id, ShelfModule.ID.value(), "boards", "board" + index, board("Board " + index));
                final boolean readable = random.nextBoolean();
                if (readable) {
                    access.read(id);
                }
                final Set<ModuleId> modules = visible ? Set.of(READER, LONER, ShelfModule.ID)
                        : Set.of(READER, LONER);
                final CappedDocuments all = new CappedDocuments(PROJECT, modules, access, DEFINITIONS, memory,
                        () -> true);
                final CappedDocuments reader = all.only(ModuleCallService.readable(DEFINITIONS, READER, modules));
                final CappedDocuments loner = all.only(ModuleCallService.readable(DEFINITIONS, LONER, modules));
                final DocumentRef ref = DocumentRef.of(id.toString());
                final boolean seen = visible && shelf != ModuleAccess.NONE && readable;

                final Optional<ShelfModule.Board> head = reader.head(ref, ShelfModule.Board.class);
                assertThat(head.map(ShelfModule.Board::title)).as("seed %d", seed)
                        .isEqualTo(seen ? Optional.of("Board " + index) : Optional.empty());
                assertThat(reader.listed(ShelfModule.BOARDS).stream().anyMatch(listed -> listed.id()
                        .equals(id.toString()))).as("seed %d", seed).isEqualTo(seen);
                assertThat(loner.head(ref, ShelfModule.Board.class)).as("seed %d", seed).isEmpty();
                assertThat(loner.listed(ShelfModule.BOARDS)).as("seed %d", seed).isEmpty();
                assertThat(loner.documents(ShelfModule.BOARDS)).as("seed %d", seed).isEmpty();
            }
        }
    }

    @Test
    @DisplayName("a head is refused for a document stored whole and for a head of another class")
    void headRefusals() {
        final UUID board = new UUID(9, 1);
        final UUID notes = new UUID(9, 2);
        final AgentContentFixtures.Memory memory = new AgentContentFixtures.Memory()
                .add(board, ShelfModule.ID.value(), "boards", "Board", board("Harbor"))
                .add(notes, ShelfModule.ID.value(), "notes", "Notes", AgentContentFixtures.content("a"));
        final AgentContentFixtures.Access access = new AgentContentFixtures.Access()
                .module(ShelfModule.ID, ModuleAccess.READ).read(board, notes);
        final CappedDocuments documents = new CappedDocuments(PROJECT, Set.of(ShelfModule.ID, READER), access,
                DEFINITIONS, memory, () -> true).only(Set.of(READER, ShelfModule.ID));

        assertThat(documents.head(DocumentRef.of(board.toString()), ShelfModule.Board.class))
                .contains(new ShelfModule.Board("Harbor"));
        assertThatThrownBy(() -> documents.head(DocumentRef.of(notes.toString()), ShelfModule.Board.class))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("is stored whole");
        assertThatThrownBy(() -> documents.head(DocumentRef.of(board.toString()), String.class))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a java.lang.String");
        assertThat(documents.head(DocumentRef.of("not-a-document"), ShelfModule.Board.class)).isEmpty();
    }

    /**
     * Encodes a board in its whole form, with its head and no parts.
     *
     * @param title the board's title
     * @return the stored content
     */
    @NotNull
    private static JsonNode board(@NotNull final String title) {
        final ObjectNode whole = JsonNodeFactory.instance.objectNode();
        whole.putObject("head").put("title", title);
        whole.putObject("parts");
        return whole;
    }

    /**
     * A module that depends on the shelf.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Reader implements ParisonModule {

        /**
         * Creates the module.
         */
        public Reader() {
        }

        /**
         * Declares the module and its dependency on the shelf.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(READER).version("1.0.0").requiresHost("^0.1").displayName("Reader");
            module.dependsOn(ShelfModule.ID, "^1.0");
        }
    }

    /**
     * A module that depends on nothing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Loner implements ParisonModule {

        /**
         * Creates the module.
         */
        public Loner() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(LONER).version("1.0.0").requiresHost("^0.1").displayName("Loner");
        }
    }
}
