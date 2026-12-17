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
import de.splatgames.parison.module.api.action.Actions;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.StringNode;

/**
 * Tests that a module's action runs in the tester as the host runs it: as a person, with the edits of nested actions
 * joining the unit, a failure as the person's answer, and a fault, a reading action that changes something or a
 * nested action outside the module's reach failing the test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleTesterActionTest {

    /**
     * The id of the module under test.
     */
    static final ModuleId ID = ModuleId.of("test.desk");

    /**
     * The id of a module the desk does not depend on.
     */
    static final ModuleId STRANGER = ModuleId.of("test.stranger");

    /**
     * The desk's notes.
     */
    static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    /**
     * Sets the last line of notes and, for a positive depth, runs itself once more one level down.
     */
    static final ActionRef<Line, Done> WRITE = ActionRef.of(ID, "line_write", 1, Line.class, Done.class);

    /**
     * Reads, but returns an edit.
     */
    static final ActionRef<Line, Done> SNEAK = ActionRef.of(ID, "sneak", 1, Line.class, Done.class);

    /**
     * Throws an unexpected exception.
     */
    static final ActionRef<Line, Done> BREAK = ActionRef.of(ID, "break", 1, Line.class, Done.class);

    /**
     * Runs an action of a module the desk does not depend on.
     */
    static final ActionRef<Line, Done> REACH = ActionRef.of(ID, "reach", 1, Line.class, Done.class);

    /**
     * Paints a cell of a grid, which a person's action may not do.
     */
    static final ActionRef<Line, Done> PAINT = ActionRef.of(ID, "paint", 1, Line.class, Done.class);

    /**
     * An action of the stranger module.
     */
    static final ActionRef<Line, Done> FOREIGN = ActionRef.of(STRANGER, "foreign", 1, Line.class, Done.class);

    /**
     * Creates the test class.
     */
    ModuleTesterActionTest() {
    }

    /**
     * Returns the notes fixture.
     *
     * @return notes with one line
     */
    @NotNull
    private static ProjectDocument<Notes> notes() {
        return new ProjectDocument<>(NOTES, "n1", "Notes", new Notes(List.of("first")));
    }

    @Test
    @DisplayName("runs an action as the test person and applies its edits to the fixtures")
    void runsAnAction() {
        final ActionRunResult<Done> result = ModuleTester.of(DeskModule.class).action(WRITE).documents(notes())
                .person("Aiko").run(new Line("n1", "second", 0));

        assertThat(result.failed()).isFalse();
        assertThat(result.requireOutput()).isEqualTo(new Done("Aiko", 1));
        assertThat(result.edits()).containsExactly(new Edit.PathEdit(DocumentRef.of("n1"),
                DocumentPath.ROOT.property("last"), null, StringNode.valueOf("second")));
        assertThat(result.applied().json(DocumentRef.of("n1")).path("last").asString()).isEqualTo("second");
    }

    @Test
    @DisplayName("the edits of nested actions join the unit in the order they were made")
    void joinsNestedEdits() {
        final ActionRunResult<Done> result = ModuleTester.of(DeskModule.class).action(WRITE).documents(notes())
                .run(new Line("n1", "x", 2));

        assertThat(result.requireOutput().edits()).isEqualTo(3);
        assertThat(result.edits()).extracting(edit -> ((Edit.PathEdit) edit).value())
                .containsExactly(StringNode.valueOf("x"), StringNode.valueOf("x1"), StringNode.valueOf("x2"));
    }

    @Test
    @DisplayName("nesting deeper than the host allows ends in a failure, not a stack overflow")
    void stopsAtTheDepth() {
        final ActionRunResult<Done> result = ModuleTester.of(DeskModule.class).action(WRITE).documents(notes())
                .run(new Line("n1", "x", Actions.MAX_DEPTH + 1));

        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).contains(String.valueOf(Actions.MAX_DEPTH));
        assertThat(result.edits()).isEmpty();
        assertThat(result.applied().json(DocumentRef.of("n1")).path("last").isMissingNode()).isTrue();
    }

    @Test
    @DisplayName("a failure is the person's answer and carries no edits")
    void reportsAFailure() {
        final ActionRunResult<Done> result = ModuleTester.of(DeskModule.class).action(WRITE).documents(notes())
                .run(new Line("n9", "x", 0));

        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).isEqualTo("There are no notes n9.");
        assertThat(result.edits()).isEmpty();
        assertThatThrownBy(result::requireOutput).isInstanceOf(AssertionError.class).hasMessageContaining("n9");
    }

    @Test
    @DisplayName("an unexpected exception, a reading action with edits and a nested action out of reach fail the test")
    void failsWhatTheServerRefuses() {
        final ModuleTester tester = ModuleTester.of(DeskModule.class);

        assertThatThrownBy(() -> tester.action(BREAK).documents(notes()).run(new Line("n1", "x", 0)))
                .isInstanceOf(AssertionError.class).hasMessageContaining("The action test.desk.break failed with");
        assertThatThrownBy(() -> tester.action(SNEAK).documents(notes()).run(new Line("n1", "x", 0)))
                .isInstanceOf(AssertionError.class).hasMessageContaining("ToolIntent.READ");
        assertThat(tester.action(REACH).documents(notes()).run(new Line("n1", "x", 0)).failure())
                .contains("test.stranger is neither");
        assertThatThrownBy(() -> tester.action(ActionRef.of(ID, "missing", 1, Line.class, Done.class)))
                .isInstanceOf(AssertionError.class).hasMessageContaining("offers no action");
    }

    @Test
    @DisplayName("an action that changes map objects or cells fails the test; the server refuses it for a person")
    void refusesObjectAndCellEdits() {
        assertThatThrownBy(() -> ModuleTester.of(DeskModule.class).action(PAINT).documents(notes())
                .run(new Line("n1", "x", 0)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("test.desk.paint")
                .hasMessageContaining("objects or cells");
    }

    /**
     * Writes the line and runs itself one level deeper while the depth lasts.
     *
     * @param call the call
     * @return how many edits the unit has after this action
     * @throws ActionFailure if the notes do not exist, or nesting goes too deep
     */
    @NotNull
    private static Done write(@NotNull final ActionCall<Line> call) throws ActionFailure {
        final Line line = call.input();
        if (call.find(NOTES, DocumentRef.of(line.notes())).isEmpty()) {
            throw new ActionFailure("There are no notes " + line.notes() + ".");
        }
        call.edits().set(DocumentRef.of(line.notes()), DocumentPath.ROOT.property("last"), null,
                StringNode.valueOf(line.text()));
        if (line.depth() > 0) {
            final String next = line.text().equals("x") || line.text().matches("x\\d+")
                    ? "x" + (line.text().length() == 1 ? 1 : Integer.parseInt(line.text().substring(1)) + 1)
                    : line.text();
            call.actions().run(WRITE, new Line(line.notes(), next, line.depth() - 1));
        }
        return new Done(call.caller().person(), call.edits().edits().size());
    }

    /**
     * Which notes to write and what.
     *
     * @param notes the notes' id
     * @param text  the text
     * @param depth how many nested runs follow
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Line(@ToolField("The notes' id") @NotNull String notes,
                       @ToolField("The text") @NotNull String text,
                       @ToolField("How many nested runs follow") int depth) {
    }

    /**
     * What an action did.
     *
     * @param person who ran it
     * @param edits  how many edits the unit had after it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Done(@ToolField("Who ran it") @NotNull String person,
                       @ToolField("How many edits the unit had") int edits) {
    }

    /**
     * The module under test.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class DeskModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public DeskModule() {
        }

        /**
         * Declares the notes and the actions.
         *
         * @param module the module's spec
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Desk");
            module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                    .initial(Notes::empty);
            module.action(WRITE, ModuleTesterActionTest::write).title("Write a line").intent(ToolIntent.CHANGE)
                    .documents(NOTES);
            module.action(SNEAK, call -> {
                call.edits().set(DocumentRef.of("n1"), DocumentPath.ROOT.property("last"), null,
                        StringNode.valueOf("sneaked"));
                return new Done(call.caller().person(), 1);
            }).title("Sneak").intent(ToolIntent.READ).documents(NOTES);
            module.action(BREAK, call -> {
                throw new IllegalStateException("on purpose");
            }).title("Break").intent(ToolIntent.READ);
            module.action(REACH, call -> call.actions().run(FOREIGN, call.input())).title("Reach")
                    .intent(ToolIntent.READ);
            module.action(PAINT, call -> {
                call.edits().cells(DocumentRef.of(call.input().notes()), Grid.kind("tiles"), "ground")
                        .paint(0, 0, 0, 1);
                return new Done(call.caller().person(), 1);
            }).title("Paint").intent(ToolIntent.CHANGE).documents(NOTES);
        }
    }
}
