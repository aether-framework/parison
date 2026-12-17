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

package de.splatgames.parison.npc.appearance;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.rig.RigContent;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link RigCreation}: a look without a rig can make one, and a refused one creates nothing.
 *
 * @author Erik Pförtner
 */
final class RigCreationTest {

    /**
     * The module under test.
     */
    private static final ModuleTester NPC = ModuleTester.of(NpcModule.class);

    /**
     * Runs the action.
     *
     * @param input the input
     * @return the run's result
     */
    @NotNull
    private static ActionRunResult<RigCreation.Created> create(@NotNull final RigCreation.Create input) {
        return NPC.action(RigCreation.CREATE).run(input);
    }

    /**
     * A rig made from a look is a new, empty rig that stores.
     */
    @Test
    @DisplayName("a rig made from a look is a new, empty rig under the given name")
    void made() {
        final ActionRunResult<RigCreation.Created> result = create(new RigCreation.Create("Townsfolk",
                Optional.empty()));

        final RigCreation.Created created = result.requireOutput();
        result.applied().assertStored();
        assertThat(result.applied().created()).hasSize(1);
        final RigContent content = result.applied().document(NpcApi.RIG, created.id());
        assertThat(content).isEqualTo(RigDocuments.fresh());
    }

    /**
     * A blank name creates nothing.
     */
    @Test
    @DisplayName("a blank name creates nothing")
    void blank() {
        final ActionRunResult<RigCreation.Created> blank = create(new RigCreation.Create("  ", Optional.empty()));

        assertThat(blank.failed()).isTrue();
        assertThat(blank.edits()).isEmpty();
    }
}
