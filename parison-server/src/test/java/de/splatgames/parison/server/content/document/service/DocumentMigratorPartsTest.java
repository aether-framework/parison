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

package de.splatgames.parison.server.content.document.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.fix.DataFix;
import de.splatgames.aether.datafixers.api.fix.DataFixerContext;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that {@link DocumentMigrator} migrates the head and every part of a document stored in parts with the fixes
 * registered under their own type references.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentMigratorPartsTest {

    /**
     * Reads JSON for the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The board type of the tests.
     */
    private static final DocumentType<Board> BOARD = DocumentType.of(ModuleId.of("acme.boards"), "board",
            Board.class);

    /**
     * The kind of the board's chunks.
     */
    private static final PartKind<Chunk> CHUNKS = PartKind.of("chunks", Chunk.class);

    /**
     * The board's definition, in data version 2.
     */
    private static final DocumentDefinition<Board> DEFINITION = ModuleDefinition.of(module -> {
        module.id(ModuleId.of("acme.boards")).version("1.0.0").requiresHost("^0.1").displayName("Boards");
        module.document(BOARD).data(new DataVersion(2), new Fixes()).initial(() -> new Board("", List.of()))
                .parts(DocumentParts.<Board, Board>of(Board.class, board -> PartedContent.builder(board).build(),
                        PartedContent::head).withKind(CHUNKS));
    }).document(BOARD).orElseThrow();

    @Test
    @DisplayName("the whole form migrates its head under the type's reference and each part under its kind's")
    void migratesWholeForm() {
        final JsonNode migrated = new DocumentMigrator().migrate(DEFINITION, json("{\"head\":{\"name\":\"A\"},"
                + "\"parts\":{\"chunks/0\":{\"cell\":1},\"rows/0\":{\"cell\":2}}}"), 1);

        assertThat(migrated.toString()).isEqualTo("{\"head\":{\"title\":\"A\"},\"parts\":{\"chunks/0\":"
                + "{\"cells\":[1]},\"rows/0\":{\"cell\":2}}}");
    }

    @Test
    @DisplayName("a head and a part migrate on their own, and only from an older data version")
    void migratesPieces() {
        final DocumentMigrator migrator = new DocumentMigrator();

        assertThat(migrator.migrateHead(DEFINITION, json("{\"name\":\"B\"}"), 1).toString())
                .isEqualTo("{\"title\":\"B\"}");
        assertThat(migrator.migratePart(DEFINITION, CHUNKS, json("{\"cell\":7}"), 1).toString())
                .isEqualTo("{\"cells\":[7]}");
        assertThatThrownBy(() -> migrator.migratePart(DEFINITION, CHUNKS, json("{}"), 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> migrator.migrate(DEFINITION, json("{}"), 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(migrator.migrate(DEFINITION, json("[1]"), 1).toString()).isEqualTo("[1]");
    }

    /**
     * Parses JSON text.
     *
     * @param text the text
     * @return the tree
     */
    @NotNull
    private static JsonNode json(@NotNull final String text) {
        return MAPPER.readTree(text);
    }

    /**
     * The board of the tests; its head is the board itself.
     *
     * @param title  the title
     * @param chunks unused
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Board(@NotNull String title, @NotNull List<Integer> chunks) {
    }

    /**
     * A chunk of the board.
     *
     * @param cells the cells
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Chunk(@NotNull List<Integer> cells) {
    }

    /**
     * Version 1 named the title {@code name} and held one {@code cell} per chunk; version 2 has a {@code title} and
     * a list {@code cells}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Fixes implements DataFixerBootstrap {

        /**
         * Creates the bootstrap.
         */
        Fixes() {
        }

        /**
         * Registers the schemas of versions 1 and 2.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
            schemas.register(new Schema(new DataVersion(2), new SimpleTypeRegistry()));
        }

        /**
         * Registers the head's fix under the type's reference and the chunks' fix under the kind's.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            fixes.register(BOARD.typeReference(), new Fix("rename-title", input -> input.remove("name")
                    .set("title", input.get("name"))));
            fixes.register(CHUNKS.typeReference(BOARD), new Fix("cell-to-cells", input -> input.remove("cell")
                    .set("cells", input.createList(Stream.of(input.get("cell"))))));
        }
    }

    /**
     * A fix from version 1 to 2.
     *
     * @param name   the fix's name
     * @param change what it does
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fix(@NotNull String name, @NotNull UnaryOperator<Dynamic<Object>> change)
            implements DataFix<Object> {

        /**
         * Returns version 1.
         *
         * @return version 1
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return new DataVersion(1);
        }

        /**
         * Returns version 2.
         *
         * @return version 2
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return new DataVersion(2);
        }

        /**
         * Applies the change.
         *
         * @param type    the type reference
         * @param input   the value
         * @param context the fixer's context
         * @return the changed value
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            return this.change.apply(input);
        }
    }
}
