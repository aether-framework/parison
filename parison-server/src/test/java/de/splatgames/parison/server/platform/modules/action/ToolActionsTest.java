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

package de.splatgames.parison.server.platform.modules.action;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.Actions;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.module.api.tool.internal.RecordedEdits;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.StringNode;

/**
 * Tests the actions an agent's tool runs: the module rules of nested actions, the place of their edits among the
 * tool's own, the depth the tool takes, faults the tool cannot hide, and the end of the call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("The actions an agent's tool runs")
final class ToolActionsTest {

    /**
     * The rig.
     */
    @NotNull
    private final ActionRig rig = new ActionRig();

    /**
     * Opens the actions of a tool of the bench module.
     *
     * @return the actions
     */
    @NotNull
    private ActionRunner.ToolActions bench() {
        return this.rig.runner().forTool(ActionRig.PROJECT, this.rig.access, this.rig.actor(), Workbench.Bench.ID);
    }

    /**
     * Records a title edit on a document.
     *
     * @param edits    the edits
     * @param document the document
     * @param title    the title
     */
    private static void title(@NotNull final RecordedEdits edits, @NotNull final String document,
                              @NotNull final String title) {
        edits.set(DocumentRef.of(document), DocumentPath.parse("/title"), null, StringNode.valueOf(title));
    }

    /**
     * The edits of actions keep their place among the tool's own, each tagged with the module that produced it.
     *
     * @throws ActionFailure never
     */
    @Test
    @DisplayName("an action's edits sit between the tool's edits before and after it, tagged with their module")
    void placesNestedEdits() throws ActionFailure {
        final RecordedEdits own = new RecordedEdits();
        final List<ToolEditRouter.Produced> produced;
        try (ActionRunner.ToolActions actions = this.bench()) {
            actions.watch(() -> own.edits().size());
            title(own, Workbench.BENCH_DOC.toString(), "first");
            final Workbench.Done done = actions.run(Workbench.Shelf.LABEL, new Workbench.Title(
                    Workbench.SHELF_DOC.toString(), "middle"));
            assertThat(done.text()).isEqualTo("middle");
            actions.run(Workbench.Bench.LABEL, new Workbench.Title(Workbench.BENCH_DOC.toString(), "own action"));
            title(own, Workbench.BENCH_DOC.toString(), "last");
            assertThat(actions.fault()).isEmpty();
            produced = actions.produced(Workbench.Bench.ID, own.edits());
        }

        assertThat(produced).extracting(ToolEditRouter.Produced::moduleId).containsExactly(
                Workbench.Bench.ID.value(), Workbench.Shelf.ID.value(), Workbench.Bench.ID.value(),
                Workbench.Bench.ID.value());
        assertThat(produced).extracting(edit -> titleOf(edit.edit())).containsExactly("first", "middle",
                "own action", "last");
    }

    /**
     * A tool may not run an action of a module its own module does not depend on.
     */
    @Test
    @DisplayName("a module the tool's module does not depend on is refused, and leaves no edits")
    void refusesStrangers() {
        try (ActionRunner.ToolActions actions = this.bench()) {
            assertThatThrownBy(() -> actions.run(Workbench.Attic.LABEL, new Workbench.Title(
                    Workbench.ATTIC_DOC.toString(), "x")))
                    .isInstanceOf(ActionFailure.class)
                    .hasMessageContaining("may run actions of its own and of the modules it depends on");
            assertThat(actions.produced(Workbench.Bench.ID, List.of())).isEmpty();
            assertThat(actions.fault()).isEmpty();
        }
    }

    /**
     * A module's fault in a nested action spoils the call even when the tool catches it.
     */
    @Test
    @DisplayName("an action that breaks is a fault the tool cannot swallow")
    void faultsStick() {
        try (ActionRunner.ToolActions actions = this.bench()) {
            try {
                actions.run(Workbench.Shelf.BOOM, new Workbench.Title(Workbench.SHELF_DOC.toString(), "x"));
            } catch (final ActionFailure | RuntimeException swallowed) {
                // The tool pretends nothing happened; the host must not.
            }
            assertThat(actions.fault()).hasValueSatisfying(sentence -> assertThat(sentence)
                    .contains("boom").contains("acme.shelf").contains("nothing was changed"));
        }
    }

    /**
     * The tool takes the outermost place of the depth limit.
     *
     * @throws ActionFailure never for the chain that fits
     */
    @Test
    @DisplayName("the tool counts as the outermost caller of the depth limit")
    void takesTheTopOfTheDepth() throws ActionFailure {
        try (ActionRunner.ToolActions actions = this.bench()) {
            actions.run(Workbench.Shelf.TREE, new Workbench.Script(nesting(Actions.MAX_DEPTH - 1), 0));
            assertThat(actions.produced(Workbench.Bench.ID, List.of())).hasSize(1);
        }
        try (ActionRunner.ToolActions actions = this.bench()) {
            assertThatThrownBy(() -> actions.run(Workbench.Shelf.TREE,
                    new Workbench.Script(nesting(Actions.MAX_DEPTH), 0)))
                    .isInstanceOf(ActionFailure.class).hasMessageContaining("at most " + Actions.MAX_DEPTH + " deep");
        }
    }

    /**
     * Actions are refused once the tool's call is over.
     */
    @Test
    @DisplayName("no action runs after the tool's call ended")
    void endsWithTheCall() {
        final ActionRunner.ToolActions actions = this.bench();
        actions.close();

        assertThatThrownBy(() -> actions.run(Workbench.Shelf.LABEL, new Workbench.Title(
                Workbench.SHELF_DOC.toString(), "late"))).isInstanceOf(IllegalStateException.class);
    }

    /**
     * A tool that runs actions counts as one busy run under the same limits as a run from a page, from its first
     * action until its call ends, so agents cannot pile up busy actions beside the limits.
     *
     * @throws ActionFailure never
     */
    @Test
    @DisplayName("a tool's actions hold one slot under the runner's limits until the tool's call ends")
    void countsUnderTheLimits() throws ActionFailure {
        final ActionRunner runner = this.rig.runner(ActionRunner.DEFAULT_BUDGET, new ActionRunner.Limits(1, 8, 32));
        final Workbench.Title shelf = new Workbench.Title(Workbench.SHELF_DOC.toString(), "middle");
        try (ActionRunner.ToolActions idle = runner.forTool(ActionRig.PROJECT, this.rig.access, this.rig.actor(),
                Workbench.Bench.ID)) {
            assertThat(idle.produced(Workbench.Bench.ID, List.of())).isEmpty();
            assertThat(runner.busy()).as("a tool that runs no action holds no slot").isZero();
        }
        final ActionRunner.ToolActions first = runner.forTool(ActionRig.PROJECT, this.rig.access, this.rig.actor(),
                Workbench.Bench.ID);
        first.run(Workbench.Shelf.LABEL, shelf);
        first.run(Workbench.Shelf.LABEL, shelf);
        assertThat(runner.busy()).as("one slot for the whole call").isEqualTo(1);
        try (ActionRunner.ToolActions second = runner.forTool(ActionRig.PROJECT, this.rig.access, this.rig.actor(),
                Workbench.Bench.ID)) {
            assertThatThrownBy(() -> second.run(Workbench.Shelf.LABEL, shelf))
                    .isInstanceOf(ActionFailure.class)
                    .hasMessageContaining("still running")
                    .hasMessageContaining("Nothing was changed.");
            assertThat(second.produced(Workbench.Bench.ID, List.of())).isEmpty();
            assertThat(second.fault()).isEmpty();
        }
        assertThat(runner.busy()).isEqualTo(1);
        assertThatThrownBy(() -> runner.run(ActionRig.PROJECT, Workbench.Bench.ID.value(), "read", 1,
                JsonNodeFactory.instance.objectNode().put("document", Workbench.BENCH_DOC.toString())
                        .put("title", "Oak"), this.rig.person))
                .as("a run from a page counts against the same slots")
                .isInstanceOf(ApiException.class).hasMessageContaining("still running");
        first.close();
        first.close();
        assertThat(runner.busy()).as("the slot is given back once").isZero();
        try (ActionRunner.ToolActions third = runner.forTool(ActionRig.PROJECT, this.rig.access, this.rig.actor(),
                Workbench.Bench.ID)) {
            assertThat(third.run(Workbench.Shelf.LABEL, shelf).text()).isEqualTo("middle");
        }
        assertThat(runner.busy()).isZero();
    }

    /**
     * Builds a tree script whose one edit sits the given number of nested actions below the first.
     *
     * @param levels the nested levels
     * @return the script
     */
    @NotNull
    private static String nesting(final int levels) {
        return "[".repeat(levels) + "e" + "]".repeat(levels);
    }

    /**
     * Reads the title a test edit sets.
     *
     * @param edit the edit
     * @return the title
     */
    @NotNull
    private static String titleOf(@NotNull final Edit edit) {
        return Objects.requireNonNull(((Edit.PathEdit) edit).value()).asString();
    }
}
