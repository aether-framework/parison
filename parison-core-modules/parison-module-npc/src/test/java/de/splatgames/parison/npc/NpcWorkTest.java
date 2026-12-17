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

package de.splatgames.parison.npc;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.npc.api.NpcApi;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link NpcWork}: onboarding offers creating characters, in every language, on the module's documents.
 *
 * @author Erik Pförtner
 */
final class NpcWorkTest {

    /**
     * The activity is declared with its names and areas.
     */
    @Test
    @DisplayName("the welcome page can offer creating characters on the cast, characters and archetypes")
    void declaresCreateCharacters() {
        final ModuleDefinition module = ModuleDefinition.of(new NpcModule());

        final ActivityDefinition activity = module.activity(NpcWork.CREATE_CHARACTERS).orElseThrow();
        assertThat(activity.displayName()).isEqualTo(LocalizedText.of("Create characters",
                Map.of("de", "Figuren anlegen", "ja", "キャラクターを作る")));
        assertThat(activity.description()).hasValueSatisfying(description ->
                assertThat(description.translations()).containsOnlyKeys("de", "ja"));
        assertThat(activity.areas()).containsExactly(NpcApi.CHARACTER, NpcApi.ARCHETYPE, NpcApi.CAST);
    }
}
