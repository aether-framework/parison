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

import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDependency;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ReleaseCheck;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.world.WorldModule;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the Characters module's release notes as the server loads them, strictly and translated, and that the core
 * modules it needs are admitted in the versions they have now.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("The Characters module's release notes")
final class NpcReleasesTest {

    /**
     * Creates the test.
     */
    NpcReleasesTest() {
    }

    /**
     * The first release is the module's current version, told as a story: three highlights, six features and the
     * smaller entries, every text in German and Japanese, nothing for administrators alone.
     */
    @Test
    @DisplayName("tell the first release as a story, translated")
    void firstRelease() {
        final ReleaseCheck releases = ModuleTester.of(NpcModule.class).releases().assertTranslated("de", "ja");
        final ReleaseDefinition first = releases.releases().getFirst();

        assertThat(releases.releases()).hasSize(1);
        assertThat(first.version()).isEqualTo(ModuleTester.of(NpcModule.class).definition().version());
        assertThat(releases.warnings()).isEmpty();
        assertThat(first.headline()).isPresent();
        assertThat(first.lead()).isPresent();
        assertThat(first.highlights()).extracting(ReleaseEntry::id).containsExactly("cast", "days", "on-the-map");
        assertThat(first.features()).extracting(ReleaseEntry::id).containsExactly("looks", "archetypes", "texts",
                "relations", "day-checks", "exports");
        assertThat(first.entries()).extracting(ReleaseEntry::id).contains("team-fields", "expressions",
                "export-keys", "agent-tools", "birthday-check", "own-aspects");
        assertThat(first.all()).noneMatch(entry -> entry.audience().administrators());
    }

    /**
     * Every dependency of the Characters and World modules on a core module admits that module's current version, so
     * a version step of Maps or Translation cannot leave characters without the modules they build on.
     */
    @Test
    @DisplayName("admit the current versions of the core modules they build on")
    void admitCurrentVersions() {
        final Map<String, ModuleDefinition> installed = definitions(List.of(MapModule.class,
                TranslationModule.class, WorldModule.class, NpcModule.class));

        for (final ModuleDefinition module : List.of(installed.get("core.npc"), installed.get("core.world"))) {
            for (final ModuleDependency dependency : module.dependencies()) {
                final ModuleDefinition target = installed.get(dependency.module().value());
                assertThat(target).as("%s needs %s", module.id(), dependency.module()).isNotNull();
                assertThat(dependency.range().matches(target.version()))
                        .as("%s needs %s %s, installed is %s", module.id(), dependency.module(), dependency.range(),
                                target.version())
                        .isTrue();
            }
        }
    }

    /**
     * Reads the definitions of modules by their ids.
     *
     * @param modules the module classes
     * @return each module's definition by its id
     */
    @NotNull
    private static Map<String, ModuleDefinition> definitions(
            @NotNull final List<Class<? extends ParisonModule>> modules) {
        return modules.stream().map(type -> ModuleTester.of(type).definition())
                .collect(Collectors.toMap(definition -> definition.id().value(), definition -> definition));
    }
}
