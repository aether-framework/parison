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

package de.splatgames.parison.module.api.manifest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.fixture.maps.MapsModule;
import de.splatgames.parison.module.api.fixture.npc.NpcModules;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.version.VersionRange;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests how the manifest carries optional dependencies, extension points, API packages and integrations, and which
 * format version it is written in.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleManifestExtensionTest {

    /**
     * The manifest of the contributing fixture module.
     */
    private static final String NPC_JSON = """
            {
              "formatVersion" : 2,
              "id" : "acme.npc",
              "version" : "1.0.0",
              "displayName" : "Characters",
              "requiresHost" : "^0.1",
              "dependencies" : [ {
                "module" : "acme.maps",
                "range" : "^1.0",
                "optional" : true
              } ],
              "documents" : [ ],
              "entryPoint" : "de.splatgames.parison.module.api.fixture.npc.NpcModules$WithLambda",
              "integrations" : [ {
                "module" : "acme.maps"
              } ]
            }
            """;

    @Test
    @DisplayName("a module with an optional dependency is written as format version 2 and reads back")
    void writesOptionalDependencyAsFormatTwo() {
        final ModuleManifest npc = ModuleManifest.of(ModuleDefinition.of(new NpcModules.WithLambda()),
                NpcModules.WithLambda.class);

        assertThat(npc.formatVersion()).isEqualTo(2);
        assertThat(npc.dependencies()).containsExactly(new ModuleManifest.Dependency(ModuleId.of("acme.maps"),
                VersionRange.parse("^1.0"), true));
        assertThat(npc.integrations()).contains(List.of(new ModuleManifest.Integration(ModuleId.of("acme.maps"))));
        assertThat(npc.toJson()).isEqualTo(NPC_JSON);
        assertThat(ModuleManifest.parse(NPC_JSON)).isEqualTo(npc);
    }

    @Test
    @DisplayName("a host writes its extension points and API packages and stays format version 1")
    void writesExtensionPoints() {
        final ModuleManifest maps = ModuleManifest.of(ModuleDefinition.of(new MapsModule()), MapsModule.class);

        assertThat(maps.formatVersion()).isEqualTo(1);
        assertThat(maps.toJson()).isEqualTo("""
                {
                  "formatVersion" : 1,
                  "id" : "acme.maps",
                  "version" : "1.2.0",
                  "displayName" : "Maps",
                  "requiresHost" : "^0.1",
                  "dependencies" : [ ],
                  "documents" : [ ],
                  "entryPoint" : "de.splatgames.parison.module.api.fixture.maps.MapsModule",
                  "extensionPoints" : [ "acme.maps/spawn-kinds@1", "acme.maps/spawn-kinds@2" ],
                  "apiPackages" : [ "de.splatgames.parison.module.api.fixture.maps.api" ]
                }
                """);
        assertThat(ModuleManifest.parse(maps.toJson())).isEqualTo(maps);
    }

    @Test
    @DisplayName("a server that reads only format version 1 refuses a format 2 manifest with a message to update")
    void olderServerRefusesFormatTwo() {
        assertThatThrownBy(() -> ModuleManifest.parse(NPC_JSON, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module manifest has format version 2, but this Parison reads format versions up to "
                        + "1; update Parison");
    }

    @Test
    @DisplayName("refuses an optional dependency in format version 1")
    void refusesOptionalDependencyInFormatOne() {
        assertThatThrownBy(() -> ModuleManifest.parse(NPC_JSON.replace("\"formatVersion\" : 2",
                "\"formatVersion\" : 1")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("The optional dependency on acme.maps needs format version 2, but the manifest "
                        + "has format version 1");
    }

    @Test
    @DisplayName("refuses invalid, foreign and repeated points, invalid packages and integrations without dependency")
    void refusesInvalidExtensionSections() {
        assertThatThrownBy(() -> manifest(List.of("acme.other/kinds@1"), List.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid extension point \"acme.other/kinds@1\": expected acme.maps/<name>@<major>, such "
                        + "as acme.maps/spawn-kinds@1");
        assertThatThrownBy(() -> manifest(List.of("acme.maps/kinds@0"), List.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> manifest(List.of("acme.maps/kinds@1", "acme.maps/kinds@1"), List.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The extension point acme.maps/kinds@1 is listed twice");
        assertThatThrownBy(() -> manifest(List.of(), List.of("com.example..api"), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid API package \"com.example..api\": expected a package name such as "
                        + "com.example.maps.api");
        assertThatThrownBy(() -> manifest(List.of(), List.of("a.b", "a.b"), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The API package a.b is listed twice");
        assertThatThrownBy(() -> manifest(List.of(), List.of(), List.of(new ModuleManifest.Integration(
                ModuleId.of("acme.quests")))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The integration with acme.quests names a module that is not a dependency");
    }

    @Test
    @DisplayName("empty sections are left out and read back as empty")
    void leavesOutEmptySections() {
        final ModuleManifest empty = manifest(List.of(), List.of(), List.of());

        assertThat(empty.extensionPoints()).isEmpty();
        assertThat(empty.apiPackages()).isEmpty();
        assertThat(empty.integrations()).isEmpty();
        assertThat(empty.toJson()).doesNotContain("extensionPoints").doesNotContain("apiPackages")
                .doesNotContain("integrations").doesNotContain("optional");
    }

    /**
     * Builds a manifest of the fixture map editor with the given extension sections.
     *
     * @param points       the extension point ids
     * @param packages     the API packages
     * @param integrations the integrations
     * @return the manifest
     */
    @NotNull
    private static ModuleManifest manifest(@NotNull final List<String> points,
                                           @NotNull final List<String> packages,
                                           @NotNull final List<ModuleManifest.Integration> integrations) {
        return new ModuleManifest(1, ModuleId.of("acme.maps"), SemanticVersion.parse("1.0.0"), "Maps",
                Optional.empty(), VersionRange.parse("^0.1"), List.of(), List.of(), "com.acme.MapsModule",
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(points),
                Optional.of(packages), Optional.of(integrations));
    }
}
