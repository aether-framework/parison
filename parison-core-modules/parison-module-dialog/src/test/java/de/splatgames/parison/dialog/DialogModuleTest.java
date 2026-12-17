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

package de.splatgames.parison.dialog;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.testing.ModuleTester;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks what the Dialogs module declares.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DialogModuleTest {

    @Test
    @DisplayName("the module declares its document and says in three languages why it needs other modules")
    void declaresItself() {
        final ModuleDefinition definition = ModuleTester.of(DialogModule.class).definition();

        assertThat(definition.id().value()).isEqualTo("core.dialog");
        assertThat(ModulePresence.of(definition).documents()).extracting(ModulePresence.Document::type)
                .containsExactly(DialogApi.TYPE);
        assertThat(definition.dependencies()).extracting(dependency -> dependency.module().value())
                .containsExactlyInAnyOrder("core.world", "core.translation", "core.npc");
        assertThat(definition.dependencies()).allSatisfy(dependency ->
                assertThat(definition.dependencyReason(dependency.module())).hasValueSatisfying(reason ->
                        assertThat(reason.translations()).containsOnlyKeys("de", "ja")));
        assertThat(definition.legal()).isPresent();
        assertThat(definition.extensionPoints()).extracting(point -> point.id())
                .containsExactly("core.dialog/nodes@1");
    }
}
