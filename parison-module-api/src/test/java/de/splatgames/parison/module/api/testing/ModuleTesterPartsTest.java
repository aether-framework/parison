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
package de.splatgames.parison.module.api.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the test kit's answers to {@code listed(...)} and {@code parts(...)} of prompts and resource providers: the
 * parts are those the type's split makes of a fixture's whole content, and a document the caller lost is gone from
 * parts as from everything else.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleTesterPartsTest {

    /**
     * The fixture module's id.
     */
    static final ModuleId ID = ModuleId.of("test.boards");

    /**
     * The parted type.
     */
    static final DocumentType<Board> BOARDS = DocumentType.of(ID, "boards", Board.class);

    /**
     * A type stored whole.
     */
    static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    /**
     * The kind of the boards' chunks.
     */
    static final PartKind<Chunk> CHUNKS = PartKind.of("chunks", Chunk.class);

    /**
     * One board layer as text.
     */
    static final ResourceRef LAYER = ResourceRef.of(ID, "layer", "boards/{board}/{layer}.txt", "text/plain");

    /**
     * Counts a board's chunks.
     */
    static final PromptRef<Count> COUNT = PromptRef.of(ID, "count", 1, Count.class);

    /**
     * The first board.
     */
    private static final ProjectDocument<Board> HARBOR = new ProjectDocument<>(BOARDS, "b1", "Harbor",
            new Board("Harbor", Map.of("chunks/ground/0,0", List.of(1, 2), "chunks/ground/1,0", List.of(3),
                    "chunks/top/0,0", List.of(9), "chunks/groundwater/0,0", List.of(7))));

    /**
     * The second board.
     */
    private static final ProjectDocument<Board> CAVE = new ProjectDocument<>(BOARDS, "b2", "Cave",
            new Board("Cave", Map.of("chunks/ground/0,0", List.of(5))));

    @Test
    @DisplayName("lists fixture documents of a type and reads a layer's parts as the type splits them")
    void readsParts() throws ToolFailure {
        final ResourceRun layers = ModuleTester.of(BoardsModule.class).resource(LAYER).documents(HARBOR, CAVE,
                new ProjectDocument<>(NOTES, "n1", "Notes", Notes.empty()));

        assertThat(layers.list()).extracting(entry -> entry.uri().value()).containsExactly(
                "parison://projects/test-project/modules/test.boards/boards/b2/ground.txt",
                "parison://projects/test-project/modules/test.boards/boards/b1/ground.txt");
        assertThat(layers.read(Map.of("board", "b1", "layer", "ground")))
                .isEqualTo(ResourceContent.text("chunks/ground/0,0=[1, 2]\nchunks/ground/1,0=[3]", "text/plain"));
        assertThat(layers.read(Map.of("board", "b1", "layer", "nothing")))
                .isEqualTo(ResourceContent.text("", "text/plain"));
        assertThatThrownBy(() -> layers.read(Map.of("board", "n1", "layer", "ground")))
                .isInstanceOf(AssertionError.class)
                .hasRootCauseMessage("The document n1 is stored whole, not in parts");
        assertThatThrownBy(() -> layers.read(Map.of("board", "b9", "layer", "ground")))
                .isInstanceOf(ToolFailure.class).hasMessage("There is no board b9");
        layers.assertListedReadable();
        layers.assertForgets(CAVE);
        assertThat(ModuleTester.of(BoardsModule.class).prompt(COUNT).documents(HARBOR)
                .render(Map.of("board", "b1")).messages().getFirst().text())
                .isEqualTo("Harbor has 2 ground chunks.");
    }

    @Test
    @DisplayName("refuses a layer that is not one key segment and a kind the type does not have")
    void refusesBadQuestions() {
        final FixtureModules boards = FixtureModules.alone(ModuleTester.of(BoardsModule.class).definition());
        assertThatThrownBy(() -> FixtureContent.parts(boards,
                List.of(HARBOR), DocumentRef.of("b1"), CHUNKS, "a/b")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The layer \"a/b\" is not one segment of a part key");
        assertThatThrownBy(() -> FixtureContent.parts(boards,
                List.of(HARBOR), DocumentRef.of("b1"), PartKind.of("rows", Chunk.class), "ground"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The documents of test.boards:boards have no parts of the kind rows");
        assertThat(FixtureContent.listed(boards, List.of(HARBOR),
                DocumentType.of(ModuleId.of("other.module"), "boards", Board.class))).isEmpty();
        assertThat(FixtureContent.listed(boards, List.of(HARBOR, CAVE),
                BOARDS)).containsExactly(new ListedDocument(BOARDS, "b2", "Cave"),
                new ListedDocument(BOARDS, "b1", "Harbor"));
    }

    /**
     * A board as a whole: its title and its chunks by key.
     *
     * @param title  the title
     * @param chunks the chunks' cells by part key
     */
    public record Board(@NotNull String title, @NotNull Map<String, List<Integer>> chunks) {
    }

    /**
     * The head of a board.
     *
     * @param title the title
     */
    public record Head(@NotNull String title) {
    }

    /**
     * A chunk of a board.
     *
     * @param cells the cells
     */
    public record Chunk(@NotNull List<Integer> cells) {
    }

    /**
     * The arguments of the count prompt.
     *
     * @param board the board's id
     */
    public record Count(@ToolField("Id of the board") @NotNull String board) {
    }

    /**
     * A module with a board type stored in parts, a resource and a prompt that read parts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class BoardsModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public BoardsModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Boards");
            module.document(BOARDS).data(new DataVersion(1), TestBootstraps.schemas(BOARDS.typeReference(), 1))
                    .initial(() -> new Board("", Map.of()))
                    .parts(DocumentParts.<Board, Head>of(Head.class, BoardsModule::split, BoardsModule::assemble)
                            .withKind(CHUNKS));
            module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                    .initial(Notes::empty);
            module.resource(LAYER, new Layers()).title("Layer").description("One layer of a board as text.");
            module.prompt(COUNT, call -> {
                final ListedDocument board = call.listed(BOARDS).stream()
                        .filter(listed -> listed.id().equals(call.input().board())).findFirst()
                        .orElseThrow(() -> new ToolFailure("There is no board " + call.input().board()));
                return PromptMessages.user(board.name() + " has " + call.parts(board.ref(), CHUNKS, "ground").size()
                        + " ground chunks.");
            }).title("Count").description("Counts a board's ground chunks.");
        }

        /**
         * Splits a board into its head and chunks.
         *
         * @param board the board
         * @return the parted content
         */
        @NotNull
        static PartedContent<Head> split(@NotNull final Board board) {
            final PartedContent.Builder<Head> builder = PartedContent.builder(new Head(board.title()));
            new TreeMap<>(board.chunks()).forEach((key, cells) -> builder.part(CHUNKS, PartKey.of(key),
                    new Chunk(cells)));
            return builder.build();
        }

        /**
         * Assembles a board from its head and chunks.
         *
         * @param content the parted content
         * @return the board
         */
        @NotNull
        static Board assemble(@NotNull final PartedContent<Head> content) {
            return new Board(content.head().title(), content.parts(CHUNKS).entrySet().stream()
                    .collect(Collectors.toMap(entry -> entry.getKey().value(), entry -> entry.getValue().cells())));
        }
    }

    /**
     * Offers each board's ground layer as text, read part by part.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Layers implements ResourceProvider {

        /**
         * Creates the provider.
         */
        Layers() {
        }

        /**
         * Lists the ground layer of every board, without reading any content.
         *
         * @param call what the caller may read
         * @return the resources
         */
        @NotNull
        @Override
        public List<ResourceEntry> list(@NotNull final ResourceCall call) {
            return call.listed(BOARDS).stream().map(board -> new ResourceEntry(LAYER.uri(call.project(),
                    Map.of("board", board.id(), "layer", "ground")), board.name(), null, "text/plain")).toList();
        }

        /**
         * Reads one layer of a board as one line per chunk.
         *
         * @param call      what the caller may read
         * @param variables the board and the layer
         * @return the text
         * @throws ToolFailure if there is no such board
         */
        @NotNull
        @Override
        public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
                throws ToolFailure {
            final String id = variables.get("board");
            final boolean board = call.listed(BOARDS).stream().anyMatch(listed -> listed.id().equals(id));
            final boolean notes = call.listed(NOTES).stream().anyMatch(listed -> listed.id().equals(id));
            if (!board && !notes) {
                throw new ToolFailure("There is no board " + id);
            }
            final SortedMap<PartKey, Chunk> chunks = call.parts(DocumentRef.of(id), CHUNKS, variables.get("layer"));
            return ResourceContent.text(chunks.entrySet().stream().map(entry -> entry.getKey().value() + "="
                    + entry.getValue().cells()).collect(Collectors.joining("\n")), "text/plain");
        }
    }
}
