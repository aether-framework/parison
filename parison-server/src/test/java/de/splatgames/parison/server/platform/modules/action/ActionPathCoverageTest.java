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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.module.api.tool.internal.RecordedEdits;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.agent.policy.PolicyAgentModes;
import de.splatgames.parison.server.platform.mcp.tool.edit.EditApplication;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.StringNode;

/**
 * Every way a person's unit of edits can take through the edit router: it is stored under the person, by the person's
 * own rights, with no agent budget, no suggestion and no agent mode in the way.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("A person's module edits take the store route everywhere")
final class ActionPathCoverageTest {

    /**
     * The rig.
     */
    @NotNull
    private final ActionRig rig = new ActionRig();

    /**
     * Creates the test.
     */
    ActionPathCoverageTest() {
    }

    /**
     * Applies edits of the bench as the rig's person.
     *
     * @param router the router
     * @param edits  the edits
     * @return what became of them
     */
    @NotNull
    private EditApplication apply(@NotNull final ToolEditRouter router, @NotNull final List<Edit> edits) {
        return router.applyUnit(this.rig.actor(), ActionRig.PROJECT, this.rig.access, edits.stream()
                .map(edit -> new ToolEditRouter.Produced(Workbench.Bench.ID.value(), edit)).toList(), false, null,
                () -> false);
    }

    /**
     * Records path edits on the bench's document.
     *
     * @param count how many
     * @return the edits
     */
    @NotNull
    private static List<Edit> paths(final int count) {
        final RecordedEdits edits = new RecordedEdits();
        for (int index = 0; index < count; index++) {
            edits.set(DocumentRef.of(Workbench.BENCH_DOC.toString()), DocumentPath.parse("/notes/n" + index), null,
                    StringNode.valueOf("v" + index));
        }
        return edits.edits();
    }

    @Test
    @DisplayName("path edits are stored under the person, beyond any agent budget")
    void storesPathsUnderThePerson() {
        final EditApplication applied = this.apply(this.rig.router(), paths(5));

        assertThat(applied.complete()).isTrue();
        assertThat(applied.edits().stored()).isEqualTo(5);
        assertThat(applied.edits().suggested()).isZero();
        final ArgumentCaptor<Actor> actor = ArgumentCaptor.forClass(Actor.class);
        verify(this.rig.patches).apply(actor.capture(), org.mockito.ArgumentMatchers.anyList());
        assertThat(actor.getValue().isAgent()).isFalse();
        assertThat(this.rig.transactions.committed()).isEqualTo(1);
    }

    @Test
    @DisplayName("a person who must have changes reviewed by an agent rule still stores, and a unit that asks to "
            + "suggest still stores")
    void neverSuggestsForAPerson() {
        this.rig.access.suggest(Action.CHANGE, Action.ADD, Action.DELETE);
        final ToolEditRouter router = this.rig.router();

        final EditApplication applied = router.applyUnit(this.rig.actor(), ActionRig.PROJECT, this.rig.access,
                paths(2).stream().map(edit -> new ToolEditRouter.Produced(Workbench.Bench.ID.value(), edit))
                        .toList(), true, "why", () -> false);

        assertThat(applied.complete()).isTrue();
        assertThat(applied.edits().stored()).isEqualTo(2);
        assertThat(applied.edits().suggested()).isZero();
    }

    @Test
    @DisplayName("the agent modes, when installed, are not asked about a person")
    void ignoresAgentModes() {
        final ToolEditRouter router = new ToolEditRouter(this.rig.queries(),
                ActionRig.provided(de.splatgames.parison.server.identity.agent.policy.AgentModes.class,
                        new PolicyAgentModes()),
                ActionRig.provided(DocumentPatches.class, this.rig.patches), ActionRig.nothing(),
                ActionRig.nothing(), this.rig.documents, this.rig.budgets(), ActionRig.nothing(),
                this.rig.transactions);

        final EditApplication applied = this.apply(router, paths(1));

        assertThat(applied.complete()).isTrue();
        assertThat(applied.edits().stored()).isEqualTo(1);
    }

    @Test
    @DisplayName("renaming, moving and trashing a document run as the person")
    void documentEditsRunAsThePerson() {
        final RecordedEdits edits = new RecordedEdits();
        final DocumentRef bench = DocumentRef.of(Workbench.BENCH_DOC.toString());
        edits.renameDocument(bench, 3, "Oak").deleteDocument(bench, 4);

        final EditApplication applied = this.apply(this.rig.router(), edits.edits());

        assertThat(applied.complete()).as(String.valueOf(applied.sentence())).isTrue();
        final UserEntity person = this.rig.person;
        verify(this.rig.documents).rename(eq(ActionRig.PROJECT), eq(Workbench.BENCH_DOC), anyString(), anyLong(),
                eq(person));
        verify(this.rig.documents).delete(eq(ActionRig.PROJECT), eq(Workbench.BENCH_DOC), anyLong(), eq(person));
    }

    @Test
    @DisplayName("creating a document runs as the person")
    void createRunsAsThePerson() {
        final RecordedEdits edits = new RecordedEdits();
        edits.createDocument(Workbench.Bench.BENCHES, null, "New",
                JsonMapper.builder().build().createObjectNode().put("title", "x"));

        final EditApplication applied = this.apply(this.rig.router(), edits.edits());

        assertThat(applied.complete()).as(String.valueOf(applied.sentence())).isTrue();
        verify(this.rig.documents).createWithContent(eq(ActionRig.PROJECT), any(), any(), eq("acme.bench"),
                eq("benches"), eq("New"), org.mockito.ArgumentMatchers.anyInt(), any(), eq(this.rig.person));
    }

    @Test
    @DisplayName("without the right, a person's unit is refused whole by the person's own rights")
    void refusesByThePersonsRights() {
        this.rig.access.module(Workbench.Bench.ID.value(), ModuleAccess.READ);

        final EditApplication applied = this.apply(this.rig.router(), paths(2));

        assertThat(applied.complete()).isFalse();
        assertThat(applied.sentence()).startsWith("You may not ").doesNotContain("agent");
        verifyNoInteractions(this.rig.patches);
        assertThat(this.rig.transactions.committed()).isZero();
    }

    @Test
    @DisplayName("object and cell edits of a person are refused whole with a sentence, never sent to the agent channel")
    void refusesPartEdits() {
        final List<Edit> edits = new java.util.ArrayList<>(paths(1));
        edits.add(new Edit.ObjectEdit(DocumentRef.of(Workbench.BENCH_DOC.toString()), "objects", "ground", "o1",
                Edit.ObjectAction.CREATE, JsonMapper.builder().build().createObjectNode(), null));

        final EditApplication applied = this.apply(this.rig.router(), edits);

        assertThat(applied.complete()).isFalse();
        assertThat(applied.sentence()).contains("Nothing was changed");
        verifyNoInteractions(this.rig.patches);
    }

    @Test
    @DisplayName("an edit of a module into a document of another module is refused as that module's fault")
    void refusesAnotherModulesDocument() {
        final RecordedEdits edits = new RecordedEdits();
        edits.set(DocumentRef.of(Workbench.ATTIC_DOC.toString()), DocumentPath.parse("/title"), null,
                StringNode.valueOf("x"));

        final EditApplication applied = this.apply(this.rig.router(), edits.edits());

        assertThat(applied.complete()).isFalse();
        assertThat(applied.sentence()).contains("fault of the module acme.bench");
        verifyNoInteractions(this.rig.patches);
    }
}
