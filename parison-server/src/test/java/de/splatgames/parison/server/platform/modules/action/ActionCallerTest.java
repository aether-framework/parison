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
import static org.mockito.Mockito.verifyNoInteractions;

import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.platform.modules.action.dto.ActionViews;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that an action learns which module runs it and what the person may do with a document, and that an action
 * declared nested only never runs from browser code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Who runs an action")
final class ActionCallerTest {

    /**
     * Builds JSON inputs.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The rig.
     */
    @NotNull
    private final ActionRig rig = new ActionRig();

    /**
     * Builds a title input.
     *
     * @param document the document
     * @return the input
     */
    @NotNull
    private static ObjectNode title(@NotNull final UUID document) {
        final ObjectNode node = JSON.createObjectNode();
        node.put("document", document.toString());
        node.put("title", "who");
        return node;
    }

    @Test
    @DisplayName("browser code cannot run a nested-only action: the endpoint answers as if it did not exist")
    void nestedOnlyIsHiddenFromBrowsers() {
        assertThatThrownBy(() -> this.rig.runner().run(ActionRig.PROJECT, Workbench.Shelf.ID.value(), "who", 1,
                title(Workbench.SHELF_DOC), this.rig.person))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).status()).isEqualTo(HttpStatus.NOT_FOUND))
                .hasMessageContaining("runs only inside the actions and tools of modules")
                .hasMessageContaining("nothing was changed");
        verifyNoInteractions(this.rig.patches);
        assertThat(this.rig.transactions.committed()).isZero();
    }

    @Test
    @DisplayName("an action run by another module's action names that module; the rights name the document's module")
    void nestedNamesTheCallingModule() {
        final ActionViews.Answer answer = this.rig.runner().run(ActionRig.PROJECT, Workbench.Bench.ID.value(), "ask",
                1, title(Workbench.SHELF_DOC), this.rig.person);

        assertThat(answer.output().get("text").asString()).isEqualTo("acme.bench; acme.shelf/change");
    }

    @Test
    @DisplayName("an action run by its own module's action names that module, and sees read-only and unknown documents")
    void ownModuleAndRights() {
        assertThat(this.rig.runner().run(ActionRig.PROJECT, Workbench.Shelf.ID.value(), "self", 1,
                title(Workbench.ATTIC_DOC), this.rig.person).output().get("text").asString())
                .isEqualTo("acme.shelf; acme.attic/read");
        assertThat(this.rig.runner().run(ActionRig.PROJECT, Workbench.Shelf.ID.value(), "self", 1,
                title(UUID.randomUUID()), this.rig.person).output().get("text").asString())
                .isEqualTo("acme.shelf; none");
    }

    @Test
    @DisplayName("an action an agent's tool runs names the tool's module")
    void toolNamesItsModule() throws ActionFailure {
        try (ActionRunner.ToolActions actions = this.rig.runner().forTool(ActionRig.PROJECT, this.rig.access,
                this.rig.actor(), Workbench.Bench.ID)) {
            final Workbench.Done done = actions.run(Workbench.Shelf.WHO, new Workbench.Title(
                    Workbench.BENCH_DOC.toString(), "who"));
            assertThat(done.text()).isEqualTo("acme.bench; acme.bench/change");
            final Workbench.Done nested = actions.run(Workbench.Bench.ASK, new Workbench.Title(
                    Workbench.SHELF_DOC.toString(), "who"));
            assertThat(nested.text()).isEqualTo("acme.bench; acme.shelf/change");
        }
    }

    @Test
    @DisplayName("browser code at the top of a call has no calling module")
    void topHasNoCaller() {
        assertThat(this.rig.runner().run(ActionRig.PROJECT, Workbench.Bench.ID.value(), "whoami", 1,
                title(Workbench.BENCH_DOC), this.rig.person).output().get("text").asString())
                .isEqualTo("browser; acme.bench/change");
    }
}
