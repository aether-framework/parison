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
package de.splatgames.parison.glazz2d.agent;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.resource.ResourceDefinition;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.tool.ToolDefinition;
import de.splatgames.parison.module.api.tool.ToolIntent;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests what the module declares for agents: read tools only, and the world as resources, without touching the Map
 * module's classes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class Glazz2dAgentDeclarationTest {

    @Test
    @DisplayName("every tool only reads and names no document type, so it can never change a map")
    void noToolWrites() {
        final ModuleDefinition definition = ModuleTester.of(Glazz2dModule.class).definition();

        assertThat(definition.tools()).extracting(tool -> tool.ref().name())
                .containsExactlyInAnyOrder("layer_roles_read", "contract_problems_read", "world_export_read");
        for (final ToolDefinition<?, ?> tool : definition.tools()) {
            assertThat(tool.intent()).as(tool.ref().id()).isEqualTo(ToolIntent.READ);
            assertThat(tool.documents()).as(tool.ref().id()).isEmpty();
            assertThat(tool.scopes()).as(tool.ref().id()).isEmpty();
            assertThat(tool.idempotent()).as(tool.ref().id()).isTrue();
        }
    }

    @Test
    @DisplayName("the world is offered as a list of files and as one file, at addresses that never overlap")
    void offersTheWorld() {
        final ModuleDefinition definition = ModuleTester.of(Glazz2dModule.class).definition();

        assertThat(definition.resources()).extracting(ResourceDefinition::ref)
                .containsExactlyInAnyOrder(Glazz2dAgent.WORLD_FILES, Glazz2dAgent.WORLD_FILE);
        assertThat(Glazz2dAgent.WORLD_FILES.uri("p1", Map.of("map", "m1")).value())
                .isEqualTo("parison://projects/p1/modules/core.glazz2d/maps/m1/world");
        assertThat(Glazz2dAgent.WORLD_FILE.uri("p1", Map.of("map", "m1", "file", "world/a_0_0.tmx"))
                .value()).isEqualTo("parison://projects/p1/modules/core.glazz2d/maps/m1/world/world%2Fa_0_0.tmx");
    }

    @Test
    @DisplayName("the tools and resources are declared without the Map module's classes, which load only in a call")
    void declaredWithoutTheMapModule() {
        final ModuleDefinition without = ModuleTester.of(Glazz2dModule.class).withoutModule(ModuleId.of("core.map"));

        assertThat(without.tools()).extracting(tool -> tool.ref().id())
                .containsExactlyInAnyOrderElementsOf(ModuleTester.of(Glazz2dModule.class).definition().tools()
                        .stream().map(tool -> tool.ref().id()).toList());
        assertThat(without.resources()).hasSize(2);
    }
}
