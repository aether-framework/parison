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

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDependency;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.api.NpcApi;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of the Characters module's declaration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NpcModuleTest {

    @Test
    @DisplayName("the module declares itself and requires the World, Translation and Map modules")
    void declaresItself() {
        final ModuleDefinition definition = ModuleTester.of(NpcModule.class).definition();

        assertThat(definition.id()).isEqualTo(NpcApi.ID);
        assertThat(definition.version().toString()).isEqualTo("0.1.0");
        assertThat(definition.displayName()).isEqualTo("Characters");
        assertThat(definition.icon()).contains("users");
        assertThat(definition.dependencies()).filteredOn(dependency -> !dependency.optional())
                .extracting(dependency -> dependency.module().value())
                .containsExactlyInAnyOrder("core.world", "core.translation", "core.map");
        assertThat(definition.dependencies()).extracting(ModuleDependency::range).doesNotContainNull();
    }

    @Test
    @DisplayName("every required module says, in English, German and Japanese, what Characters uses it for")
    void explainsEveryDependency() {
        final ModuleDefinition definition = ModuleTester.of(NpcModule.class).definition();

        assertThat(definition.dependencies()).filteredOn(dependency -> !dependency.optional())
                .allSatisfy(dependency -> assertThat(definition.dependencyReason(dependency.module()))
                        .hasValueSatisfying(reason -> assertThat(reason.translations()).containsOnlyKeys("de", "ja")));
        assertThat(definition.dependencyReason(ModuleId.of("core.world")))
                .hasValueSatisfying(reason -> assertThat(reason.text())
                        .isEqualTo("for its calendar and clock, which schedules run on"));
    }

    @Test
    @DisplayName("the published presence agrees with the module's declaration")
    void presenceAgrees() {
        final ModuleDefinition definition = ModuleTester.of(NpcModule.class).definition();
        final ModulePresence declared = ModulePresence.of(definition);
        final ModulePresence published = NpcApi.presence(definition.version());

        assertThat(published.id()).isEqualTo(declared.id());
        assertThat(published.displayName()).isEqualTo(declared.displayName());
        assertThat(published.extensionPoints()).containsExactlyInAnyOrderElementsOf(declared.extensionPoints());
        final ModulePresence.Document character = declared.documents().stream()
                .filter(document -> document.type().equals(NpcApi.CHARACTER)).findFirst().orElseThrow();
        assertThat(published.documents()).singleElement().satisfies(document -> {
            assertThat(document.type()).isEqualTo(NpcApi.CHARACTER);
            assertThat(document.version()).isEqualTo(character.version());
            assertThat(document.views()).isEqualTo(character.views());
        });
        assertThat(declared.documents()).filteredOn(document -> document.type().equals(NpcApi.ARCHETYPE))
                .extracting(ModulePresence.Document::version).containsExactly(NpcApi.CHARACTER_VERSION);
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("the module declares its license and copyright")
    void declaresItsLicense() {
        final de.splatgames.parison.module.api.legal.ModuleLegal legal =
                de.splatgames.parison.module.api.ModuleDefinition.of(new NpcModule()).legal().orElseThrow();

        org.assertj.core.api.Assertions.assertThat(legal.license()).contains("Apache-2.0");
        org.assertj.core.api.Assertions.assertThat(legal.copyright())
                .contains("2026 Splatgames.de Software and Contributors");
    }
}
