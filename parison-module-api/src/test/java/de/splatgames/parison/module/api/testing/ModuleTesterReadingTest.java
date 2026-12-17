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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.testing.ModuleTesterPartsTest.Board;
import de.splatgames.parison.module.api.testing.ModuleTesterPartsTest.BoardsModule;
import de.splatgames.parison.module.api.testing.ModuleTesterPartsTest.Head;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that runs of a module's tools and resources read the documents of a module it depends on, heads alone
 * included, once its test names that module with {@link ModuleTester#reading(Class)}, and never change them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleTesterReadingTest {

    /**
     * The id of the module that depends on the boards.
     */
    static final ModuleId VIEWER = ModuleId.of("test.viewer");

    /**
     * Reads a board of the boards module.
     */
    static final ToolRef<Look, Seen> LOOK = ToolRef.of(VIEWER, "boards_read", 1, Look.class, Seen.class);

    /**
     * Tries to rename a board of the boards module, which no tool of another module may do.
     */
    static final ToolRef<Look, Seen> RENAME = ToolRef.of(VIEWER, "boards_rename", 1, Look.class, Seen.class);

    /**
     * A board's title as a resource, read from its head.
     */
    static final ResourceRef TITLE = ResourceRef.of(VIEWER, "title", "boards/{board}/title", "text/plain");

    /**
     * A board of the boards module, stored in parts.
     */
    private static final ProjectDocument<Board> HARBOR = new ProjectDocument<>(ModuleTesterPartsTest.BOARDS, "b1",
            "Harbor", new Board("Harbor", Map.of("chunks/ground/0,0", List.of(1, 2), "chunks/ground/1,0",
            List.of(3), "chunks/top/0,0", List.of(9))));

    /**
     * Notes of the boards module, stored whole.
     */
    private static final ProjectDocument<Notes> NOTES = new ProjectDocument<>(ModuleTesterPartsTest.NOTES, "n1",
            "Notes", Notes.empty());

    @Test
    @DisplayName("a tool reads the head, the parts and the list of a dependency's documents")
    void readsTheDependency() {
        final ToolRunResult<Seen> seen = ModuleTester.of(ViewerModule.class).reading(BoardsModule.class).tool(LOOK)
                .documents(HARBOR, NOTES).call(new Look("b1"));

        assertThat(seen.requireOutput()).isEqualTo(new Seen("Harbor", 2, 1, 1));
        assertThat(seen.edits()).isEmpty();
        assertThat(ModuleTester.of(ViewerModule.class).reading(BoardsModule.class).tool(LOOK).documents(HARBOR)
                .call(new Look("b9")).failure()).isEqualTo("There is no board b9");
    }

    @Test
    @DisplayName("a head is refused for a document stored whole, and a resource reads heads as tools do")
    void headsOfWholeDocumentsAndResources() throws ToolFailure {
        assertThatThrownBy(() -> ModuleTester.of(ViewerModule.class).reading(BoardsModule.class).tool(LOOK)
                .documents(HARBOR, NOTES).call(new Look("n1")))
                .isInstanceOf(AssertionError.class)
                .hasRootCauseMessage("The document n1 is stored whole, not in parts");
        final ResourceRun titles = ModuleTester.of(ViewerModule.class).reading(BoardsModule.class).resource(TITLE)
                .documents(HARBOR);
        assertThat(titles.read(Map.of("board", "b1"))).isEqualTo(ResourceContent.text("Harbor", "text/plain"));
        assertThatThrownBy(() -> titles.read(Map.of("board", "b2"))).isInstanceOf(ToolFailure.class);
    }

    @Test
    @DisplayName("without reading the dependency, its fixtures fail the run as documents the module cannot see")
    void fixturesNeedReading() {
        assertThatThrownBy(() -> ModuleTester.of(ViewerModule.class).tool(LOOK).documents(HARBOR)
                .call(new Look("b1")))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("is a test.boards:boards, which test.viewer does not declare")
                .hasMessageContaining("ModuleTester.reading(...)");
        assertThatThrownBy(() -> ModuleTester.of(ViewerModule.class).resource(TITLE).documents(HARBOR)
                .read(Map.of("board", "b1")))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("which test.viewer does not declare");
    }

    @Test
    @DisplayName("a module reads only modules it depends on")
    void readsOnlyDependencies() {
        assertThatThrownBy(() -> ModuleTester.of(BoardsModule.class).reading(ViewerModule.class))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Module test.boards does not depend on test.viewer");
    }

    @Test
    @DisplayName("an edit to a dependency's document fails the run and stores nothing, as the server refuses it")
    void neverChangesTheDependency() {
        assertThatThrownBy(() -> ModuleTester.of(ViewerModule.class).reading(BoardsModule.class).tool(RENAME)
                .documents(HARBOR).call(new Look("b1")))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("returned an edit to b1, a test.boards:boards of the module test.boards")
                .hasMessageContaining("changes only its own module's");
    }

    /**
     * The input of the viewer's tools.
     *
     * @param board the board's id
     */
    public record Look(@ToolField("Id of the board") @NotNull String board) {
    }

    /**
     * What the viewer saw of a board.
     *
     * @param title  the title, from the head
     * @param ground the ground chunks
     * @param top    the top chunks
     * @param boards how many boards the caller may read
     */
    public record Seen(@ToolField("Title") @NotNull String title,
                       @ToolField("Ground chunks") int ground,
                       @ToolField("Top chunks") int top,
                       @ToolField("Boards") int boards) {
    }

    /**
     * A module that depends on the boards module, reads its boards and once tries to change one.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ViewerModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public ViewerModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(VIEWER).version("1.0.0").requiresHost("^0.1").displayName("Viewer");
            module.dependsOn(ModuleTesterPartsTest.ID, "^1.0");
            module.tool(LOOK, call -> {
                final DocumentRef board = DocumentRef.of(call.input().board());
                final Head head = call.head(board, Head.class)
                        .orElseThrow(() -> new ToolFailure("There is no board " + call.input().board()));
                return ToolResult.of(new Seen(head.title(), call.parts(board, ModuleTesterPartsTest.CHUNKS,
                        "ground").size(), call.parts(board, ModuleTesterPartsTest.CHUNKS, "top").size(),
                        call.listed(ModuleTesterPartsTest.BOARDS).size()));
            }).title("Look").description("Reads a board.").intent(ToolIntent.READ);
            module.tool(RENAME, call -> {
                call.edits().setText(DocumentRef.of(call.input().board()), DocumentPath.ROOT.property("head")
                        .property("title"), "Harbor", "Port");
                return ToolResult.of(new Seen("Port", 0, 0, 0), call.edits());
            }).title("Rename").description("Renames a board.").intent(ToolIntent.CHANGE);
            module.resource(TITLE, new Titles()).title("Title").description("A board's title.");
        }
    }

    /**
     * Reads a board's title from its head.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Titles implements ResourceProvider {

        /**
         * Creates the provider.
         */
        Titles() {
        }

        /**
         * Reads a board's title.
         *
         * @param call      what the caller may read
         * @param variables the board
         * @return the title
         * @throws ToolFailure if the caller may read no such board
         */
        @NotNull
        @Override
        public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
                throws ToolFailure {
            final String id = variables.get("board");
            return ResourceContent.text(call.head(DocumentRef.of(id), Head.class)
                    .orElseThrow(() -> new ToolFailure("There is no board " + id)).title(), "text/plain");
        }
    }
}
