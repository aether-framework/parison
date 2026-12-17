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
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTesterActionTest.DeskModule;
import de.splatgames.parison.module.api.testing.ModuleTesterActionTest.Done;
import de.splatgames.parison.module.api.testing.ModuleTesterActionTest.Line;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.StringNode;

/**
 * Tests that a tool runs actions in the tester as the host runs them: its call is an {@link ActionCall}, the edits
 * of the actions it runs join its own in the order they were made, each counts as made by the module whose action
 * made it, a refused action leaves nothing, and an action out of reach or a reading tool whose actions change
 * something end the run as on the server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleTesterToolActionsTest {

    /**
     * The id of the module under test.
     */
    static final ModuleId CLERK = ModuleId.of("test.clerk");

    /**
     * The clerk's memos.
     */
    static final DocumentType<Notes> MEMOS = DocumentType.of(CLERK, "memos", Notes.class);

    /**
     * Writes its memo, has the desk write a line, and writes its memo again.
     */
    static final ToolRef<Line, Done> COPY = ToolRef.of(CLERK, "memo_copy", 1, Line.class, Done.class);

    /**
     * A reading tool that has the desk write a line.
     */
    static final ToolRef<Line, Done> PEEK = ToolRef.of(CLERK, "memo_peek", 1, Line.class, Done.class);

    /**
     * Tries the stamp, which fails after it wrote, and writes its memo instead.
     */
    static final ToolRef<Line, Done> TRY = ToolRef.of(CLERK, "memo_try", 1, Line.class, Done.class);

    /**
     * Writes the memo and then has the desk write to notes that do not exist, which fails.
     */
    static final ActionRef<Line, Done> STAMP = ActionRef.of(CLERK, "stamp", 1, Line.class, Done.class);

    /**
     * The memo every test writes to.
     */
    private static final DocumentRef MEMO = DocumentRef.of("m1");

    /**
     * The desk's notes every test writes to.
     */
    private static final DocumentRef NOTE = DocumentRef.of("n1");

    /**
     * Creates the test class.
     */
    ModuleTesterToolActionsTest() {
    }

    /**
     * Places the edits of the action a tool runs between the tool's own, each as made by its module, and applies
     * them all.
     */
    @Test
    @DisplayName("a tool's run actions join its edits in order, each counted as its own module's")
    void joinsTheActionEdits() {
        final ToolRunResult<Done> result = ModuleTester.of(ClerkModule.class).reading(DeskModule.class).tool(COPY)
                .documents(memo(), note()).call(new Line("n1", "by the desk", 0));

        assertThat(result.failed()).isFalse();
        assertThat(result.edits()).containsExactly(set(MEMO, null, "before"), set(NOTE, null, "by the desk"),
                set(MEMO, "before", "after"));
        assertThat(result.applied().assertStored().refused()).isEmpty();
        assertThat(result.applied().json(NOTE).path("last").asString()).isEqualTo("by the desk");
        assertThat(result.applied().json(MEMO).path("last").asString()).isEqualTo("after");
    }

    /**
     * Counts the edits of a nested action of another module under test as that module's, as the server does, so an
     * action under test may have a dependency change the dependency's own documents.
     */
    @Test
    @DisplayName("an action under test may have a dependency's action change that module's documents")
    void actionsCountNestedEditsForTheirModule() {
        final ActionRunResult<Done> result = ModuleTester.of(ClerkModule.class).reading(DeskModule.class)
                .action(STAMP).documents(memo(), note()).run(new Line("n1", "by the desk", 0));

        assertThat(result.failed()).as("%s", result.failure()).isFalse();
        assertThat(result.edits()).containsExactly(set(MEMO, null, "stamped"), set(NOTE, null, "by the desk"));
        assertThat(result.applied().assertStored().refused()).isEmpty();
        assertThat(result.applied().json(NOTE).path("last").asString()).isEqualTo("by the desk");
        assertThat(result.applied().json(MEMO).path("last").asString()).isEqualTo("stamped");
    }

    /**
     * Leaves out every edit of an action that failed, its nested ones included, when the tool goes on.
     */
    @Test
    @DisplayName("a refused action leaves no edits when the tool goes on")
    void dropsRefusedActions() {
        final ToolRunResult<Done> result = ModuleTester.of(ClerkModule.class).reading(DeskModule.class).tool(TRY)
                .documents(memo(), note()).call(new Line("n9", "lost", 0));

        assertThat(result.failed()).isFalse();
        assertThat(result.edits()).containsExactly(set(MEMO, null, "fallback"));
    }

    /**
     * Refuses an action of a module the test does not read, with a pointer to the fix.
     */
    @Test
    @DisplayName("an action of a module the test does not read is refused with a pointer to reading(...)")
    void refusesUnreadModules() {
        final ToolRunResult<Done> result = ModuleTester.of(ClerkModule.class).tool(COPY).documents(memo())
                .call(new Line("n1", "x", 0));

        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).contains("test.desk", "ModuleTester.reading(...)");
        assertThat(result.edits()).isEmpty();
    }

    /**
     * Fails the test when a reading tool's action changes something, as the server refuses the call.
     */
    @Test
    @DisplayName("a reading tool whose action changes something fails the test")
    void readingToolsStayReading() {
        assertThatThrownBy(() -> ModuleTester.of(ClerkModule.class).reading(DeskModule.class).tool(PEEK)
                .documents(memo(), note()).call(new Line("n1", "x", 0)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("ToolIntent.READ")
                .hasMessageContaining("the actions it ran made 1 edits");
    }

    /**
     * Returns the memo fixture.
     *
     * @return an empty memo
     */
    @NotNull
    private static ProjectDocument<Notes> memo() {
        return new ProjectDocument<>(MEMOS, MEMO.id(), "Memo", Notes.empty());
    }

    /**
     * Returns the desk's notes fixture.
     *
     * @return notes with one line
     */
    @NotNull
    private static ProjectDocument<Notes> note() {
        return new ProjectDocument<>(ModuleTesterActionTest.NOTES, NOTE.id(), "Notes", new Notes(List.of("first")));
    }

    /**
     * Returns the edit that sets a document's last line.
     *
     * @param document the document
     * @param base     the line the edit expects, {@code null} for none
     * @param text     the line
     * @return the edit
     */
    @NotNull
    private static Edit set(@NotNull final DocumentRef document, @Nullable final String base,
                            @NotNull final String text) {
        return new Edit.PathEdit(document, DocumentPath.ROOT.property("last"),
                base == null ? null : StringNode.valueOf(base), StringNode.valueOf(text));
    }

    /**
     * Sets the memo's last line.
     *
     * @param call the call
     * @param base the line the edit expects, {@code null} for none
     * @param text the line
     */
    private static void memo(@NotNull final ToolCall<?> call, @Nullable final String base,
                             @NotNull final String text) {
        call.edits().set(MEMO, DocumentPath.ROOT.property("last"), base == null ? null : StringNode.valueOf(base),
                StringNode.valueOf(text));
    }

    /**
     * Writes the memo, has the desk write, and writes the memo again.
     *
     * @param call the call
     * @return what was done
     * @throws ToolFailure if the desk's action is refused
     */
    @NotNull
    private static ToolResult<Done> copy(@NotNull final ToolCall<Line> call) throws ToolFailure {
        memo(call, null, "before");
        try {
            ((ActionCall<Line>) call).actions().run(ModuleTesterActionTest.WRITE, call.input());
        } catch (final ActionFailure failure) {
            throw new ToolFailure(failure.getMessage());
        }
        memo(call, "before", "after");
        return ToolResult.of(new Done(call.caller().person(), call.edits().edits().size()), call.edits());
    }

    /**
     * The module under test, which depends on the desk.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ClerkModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public ClerkModule() {
        }

        /**
         * Declares the memos, the tools and the stamp.
         *
         * @param module the module's spec
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(CLERK).version("1.0.0").requiresHost("^0.1").displayName("Clerk");
            module.dependsOn(ModuleTesterActionTest.ID, "^1.0");
            module.document(MEMOS).data(new DataVersion(1), TestBootstraps.schemas(MEMOS.typeReference(), 1))
                    .initial(Notes::empty);
            module.tool(COPY, ModuleTesterToolActionsTest::copy).title("Copy").description("Copies a line.")
                    .intent(ToolIntent.CHANGE).documents(MEMOS);
            module.tool(PEEK, call -> {
                try {
                    ((ActionCall<Line>) call).actions().run(ModuleTesterActionTest.WRITE, call.input());
                } catch (final ActionFailure failure) {
                    throw new ToolFailure(failure.getMessage());
                }
                return ToolResult.of(new Done(call.caller().person(), 0), call.edits());
            }).title("Peek").description("Looks at a line.").intent(ToolIntent.READ);
            module.tool(TRY, call -> {
                try {
                    ((ActionCall<Line>) call).actions().run(STAMP, call.input());
                } catch (final ActionFailure refused) {
                    memo(call, null, "fallback");
                }
                return ToolResult.of(new Done(call.caller().person(), 1), call.edits());
            }).title("Try").description("Tries the stamp.").intent(ToolIntent.CHANGE).documents(MEMOS);
            module.action(STAMP, call -> {
                memo(call, null, "stamped");
                return call.actions().run(ModuleTesterActionTest.WRITE, call.input());
            }).title("Stamp").intent(ToolIntent.CHANGE).documents(MEMOS);
        }
    }
}
