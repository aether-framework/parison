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

package de.splatgames.parison.cutscene;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.testing.ModuleTester;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks what the Cutscenes module declares.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CutsceneModuleTest {

    @Test
    @DisplayName("the module declares its documents and says in three languages why it needs other modules")
    void declaresItself() {
        final ModuleDefinition definition = ModuleTester.of(CutsceneModule.class).definition();

        assertThat(definition.id().value()).isEqualTo("core.cutscene");
        assertThat(ModulePresence.of(definition).documents()).extracting(ModulePresence.Document::type)
                .containsExactly(CutsceneApi.SCENE, CutsceneApi.SETTINGS);
        assertThat(definition.dependencies()).extracting(dependency -> dependency.module().value())
                .containsExactlyInAnyOrder("core.map", "core.npc", "core.translation", "core.world");
        assertThat(definition.dependencies()).allSatisfy(dependency ->
                assertThat(definition.dependencyReason(dependency.module())).hasValueSatisfying(reason ->
                        assertThat(reason.translations()).containsOnlyKeys("de", "ja")));
        assertThat(definition.legal()).isPresent();
        assertThat(definition.apiPackages()).containsExactly("de.splatgames.parison.cutscene.api");
        assertThat(definition.extensionPoints()).extracting(point -> point.id())
                .containsExactlyInAnyOrder("core.cutscene/steps@1", "core.cutscene/formats@1");
    }
}
