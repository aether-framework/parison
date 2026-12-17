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

package de.splatgames.parison.module.api.extension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleDependency;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.data.DataFixers;
import de.splatgames.parison.module.api.fixture.maps.MapsModule;
import de.splatgames.parison.module.api.fixture.maps.api.MapsApi;
import de.splatgames.parison.module.api.fixture.maps.api.SpawnKind;
import de.splatgames.parison.module.api.fixture.maps.api.terrain.TerrainKind;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.version.VersionRange;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Tests the declaration of optional dependencies, extension points and integrations in a module definition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExtensionDeclarationTest {

    /**
     * The id of the contributing test module.
     */
    private static final ModuleId NPC = ModuleId.of("acme.npc");

    @Test
    @DisplayName("a host declares extension points and derives its API packages from their types")
    void declaresExtensionPoints() {
        final ModuleDefinition maps = ModuleDefinition.of(new MapsModule());

        assertThat(maps.extensionPoints()).containsExactly(MapsApi.SPAWN_KINDS, MapsApi.SPAWN_KINDS_2);
        assertThat(maps.apiPackages()).containsExactly(SpawnKind.class.getPackageName());
        assertThat(maps.integrations()).isEmpty();
    }

    @Test
    @DisplayName("an API package covers its sub-packages, so a package inside another is not listed again")
    void apiPackagesCoverSubPackages() {
        final ModuleDefinition terrain = ModuleDefinition.of(module -> {
            identity(module);
            module.extensionPoint(ExtensionPoint.of(NPC, "terrain", 1, TerrainKind.class))
                    .extensionPoint(ExtensionPoint.of(NPC, "kinds", 1, SpawnKind.class));
        });
        final ModuleDefinition inner = ModuleDefinition.of(module -> {
            identity(module);
            module.extensionPoint(ExtensionPoint.of(NPC, "terrain", 1, TerrainKind.class));
        });

        assertThat(terrain.apiPackages()).containsExactly(SpawnKind.class.getPackageName());
        assertThat(inner.apiPackages()).containsExactly(TerrainKind.class.getPackageName());
    }

    @Test
    @DisplayName("a module names further API packages, and one that covers the derived ones replaces them")
    void namesApiPackages() {
        final String derived = SpawnKind.class.getPackageName();
        final ModuleDefinition beside = ModuleDefinition.of(module -> {
            identity(module);
            module.apiPackage("com.example.scenes.api").apiPackage("com.example.scenes.api")
                    .extensionPoint(ExtensionPoint.of(NPC, "kinds", 1, SpawnKind.class));
        });
        final ModuleDefinition above = ModuleDefinition.of(module -> {
            identity(module);
            module.extensionPoint(ExtensionPoint.of(NPC, "kinds", 1, SpawnKind.class))
                    .apiPackage(derived.substring(0, derived.lastIndexOf('.')));
        });

        assertThat(beside.apiPackages()).containsExactly("com.example.scenes.api", derived);
        assertThat(ModuleManifest.of(beside, MapsModule.class).apiPackages()).contains(beside.apiPackages());
        assertThat(beside.withPayloads(List.of(PayloadDefinition.of(PayloadType.of(NPC, "rope"), new DataVersion(1),
                DataFixers.none(new DataVersion(1))))).apiPackages()).isEqualTo(beside.apiPackages());
        assertThat(above.apiPackages()).containsExactly(derived.substring(0, derived.lastIndexOf('.')));
    }

    @Test
    @DisplayName("reports an API package that is no package name")
    void reportsApiPackageNames() {
        assertThat(problems(module -> {
            identity(module);
            module.apiPackage("com.example.").apiPackage("");
        })).containsExactly("\"com.example.\" is no name of an API package; give the name of a package, such as "
                + "com.example.maps.api", "\"\" is no name of an API package; give the name of a package, such as "
                + "com.example.maps.api");
    }

    @Test
    @DisplayName("a contributor declares an optional dependency and an integration whose supplier is not called")
    void declaresIntegration() {
        final AtomicInteger created = new AtomicInteger();
        final ModuleIntegration integration = spec -> { };
        final ModuleDefinition npc = ModuleDefinition.of(module -> {
            identity(module);
            module.optionalDependency(MapsApi.ID, "^1.0")
                    .dependsOn(ModuleId.of("acme.cast"), "^2.0")
                    .integration(MapsApi.ID, () -> {
                        created.incrementAndGet();
                        return integration;
                    });
        });

        assertThat(npc.dependencies()).containsExactly(
                new ModuleDependency(MapsApi.ID, VersionRange.parse("^1.0"), true),
                new ModuleDependency(ModuleId.of("acme.cast"), VersionRange.parse("^2.0")));
        assertThat(npc.integrations()).singleElement()
                .satisfies(declared -> assertThat(declared.target()).isEqualTo(MapsApi.ID));
        assertThat(npc.integration(MapsApi.ID)).isPresent();
        assertThat(npc.integration(ModuleId.of("acme.cast"))).isEmpty();
        assertThat(npc.extensionPoints()).isEmpty();
        assertThat(npc.apiPackages()).isEmpty();
        assertThat(created).hasValue(0);
        assertThat(npc.integrations().getFirst().create()).isSameAs(integration);
        assertThat(created).hasValue(1);
    }

    @Test
    @DisplayName("reports foreign, repeated and non-module extension points")
    void reportsExtensionPointProblems() {
        final List<String> problems = problems(module -> {
            identity(module);
            module.extensionPoint(MapsApi.SPAWN_KINDS)
                    .extensionPoint(ExtensionPoint.of(NPC, "names", 1, String.class))
                    .extensionPoint(ExtensionPoint.of(NPC, "kinds", 1, SpawnKind.class))
                    .extensionPoint(ExtensionPoint.of(NPC, "kinds", 1, SpawnKind.class));
        });

        assertThat(problems).containsExactly(
                "The extension point acme.maps/spawn-kinds@1 belongs to module acme.maps, not to acme.npc; a module "
                        + "declares only its own points, created with ExtensionPoint.of(acme.npc, ...)",
                "The type java.lang.String of extension point acme.npc/names@1 is not a class of the module; declare "
                        + "the type in the module's API package",
                "The extension point acme.npc/kinds@1 is declared more than once; declare each point once");
    }

    @Test
    @DisplayName("reports integrations without dependency, repeated, with the module itself, and repeated "
            + "dependencies of either kind")
    void reportsIntegrationProblems() {
        final List<String> problems = problems(module -> {
            identity(module);
            module.optionalDependency(MapsApi.ID, "^1.0")
                    .dependsOn(MapsApi.ID, "^1.0")
                    .optionalDependency(NPC, "^1.0")
                    .integration(ModuleId.of("acme.quests"), () -> spec -> { })
                    .integration(MapsApi.ID, () -> spec -> { })
                    .integration(MapsApi.ID, () -> spec -> { })
                    .integration(NPC, () -> spec -> { });
        });

        assertThat(problems).containsExactly(
                "The dependency on acme.maps is declared more than once; declare it once, with dependsOn if the "
                        + "module needs it or optionalDependency if it can do without",
                "The module depends on itself; remove optionalDependency(acme.npc, ...)",
                "The integration with acme.quests needs a dependency on it; declare "
                        + "module.optionalDependency(ModuleId.of(\"acme.quests\"), \"^1.0\")",
                "The integration with acme.maps is declared more than once; declare one integration per module and "
                        + "contribute everything in it",
                "The module declares an integration with itself; an integration contributes to another module's "
                        + "extension points");
    }

    @Test
    @DisplayName("a described point describes each contribution, containing a describer that fails or returns null")
    void describesContributions() {
        final List<ContributionFailure> failures = new ArrayList<>();
        final ModuleDefinition maps = ModuleDefinition.of(module -> {
            module.id(MapsApi.ID).version("1.0.0").requiresHost("^0.1").displayName("Maps");
            module.extensionPoint(MapsApi.SPAWN_KINDS, kind -> switch (kind.label()) {
                case "boom" -> throw new IllegalStateException("broken describer");
                case "none" -> null;
                default -> JsonNodeFactory.instance.objectNode().put("label", kind.label());
            });
            module.extensionPoint(MapsApi.SPAWN_KINDS_2);
        });

        assertThat(maps.extensionPoints()).containsExactly(MapsApi.SPAWN_KINDS, MapsApi.SPAWN_KINDS_2);
        assertThat(maps.describes(MapsApi.SPAWN_KINDS.id())).isTrue();
        assertThat(maps.describes(MapsApi.SPAWN_KINDS_2.id())).isFalse();
        assertThat(maps.describe(kind("NPC", failures)).orElseThrow().toString())
                .isEqualTo("{\"label\":\"NPC\"}");
        assertThat(maps.describe(kind("boom", failures))).isEmpty();
        assertThat(maps.describe(kind("none", failures))).isEmpty();
        assertThat(failures).extracting(ContributionFailure::contributor).containsExactly(NPC);
        assertThatThrownBy(() -> maps.describes(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> maps.describe(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a described point is checked like any other, and a null describer is refused")
    void checksDescribedPoints() {
        final List<String> problems = problems(module -> {
            identity(module);
            module.extensionPoint(MapsApi.SPAWN_KINDS, kind -> JsonNodeFactory.instance.nullNode());
        });

        assertThat(problems).singleElement().asString().contains("belongs to module acme.maps");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            identity(module);
            module.extensionPoint(ExtensionPoint.of(NPC, "kinds", 1, SpawnKind.class), null);
        })).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects null arguments and calls after define returned")
    void rejectsNullsAndLateCalls() {
        final ModuleSpec[] kept = new ModuleSpec[1];
        ModuleDefinition.of(module -> {
            identity(module);
            kept[0] = module;
            assertThatThrownBy(() -> module.optionalDependency(null, "^1.0")).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> module.extensionPoint(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> module.integration(MapsApi.ID, null)).isInstanceOf(NullPointerException.class);
        });

        assertThatThrownBy(() -> kept[0].extensionPoint(MapsApi.SPAWN_KINDS))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> kept[0].optionalDependency(MapsApi.ID, "^1.0"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> kept[0].integration(MapsApi.ID, () -> spec -> { }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(new ModuleDependency(MapsApi.ID, VersionRange.parse("^1.0")).optional()).isFalse();
    }

    /**
     * Makes a contribution of a spawn kind by the contributing test module.
     *
     * @param label    the kind's label
     * @param failures receives the contribution's failures
     * @return the contribution
     */
    @NotNull
    private static Contributed<SpawnKind> kind(@NotNull final String label,
                                               @NotNull final List<ContributionFailure> failures) {
        return Contributed.of(MapsApi.SPAWN_KINDS, NPC, (SpawnKind) () -> label).reportingTo(failures::add);
    }

    /**
     * Declares the identity of the contributing test module.
     *
     * @param module the specification
     */
    private static void identity(@NotNull final ModuleSpec module) {
        module.id(NPC).version("1.0.0").requiresHost("^0.1").displayName("Characters");
    }

    /**
     * Returns the problems of a declaration.
     *
     * @param module the declaration
     * @return the problems, in order
     */
    @NotNull
    private static List<String> problems(@NotNull final ParisonModule module) {
        try {
            ModuleDefinition.of(module);
        } catch (final ModuleDefinitionException exception) {
            return exception.problems();
        }
        throw new AssertionError("The declaration has no problems");
    }
}
