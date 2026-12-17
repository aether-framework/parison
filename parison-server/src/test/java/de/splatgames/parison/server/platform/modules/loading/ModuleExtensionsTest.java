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

package de.splatgames.parison.server.platform.modules.loading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.ContributionFailure;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.version.VersionRange;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests how {@link ModuleScanner} loads modules with optional dependencies, runs their integrations in a second phase
 * and refuses what does not fit, with fixture modules compiled apart from the tests: a map editor {@code acme.maps}
 * that opens an extension point and modules that contribute to it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleExtensionsTest {

    /**
     * The map editor's id.
     */
    private static final ModuleId MAPS = ModuleId.of("acme.maps");

    /**
     * The NPC module's id.
     */
    private static final ModuleId NPC = ModuleId.of("acme.npc");

    /**
     * The id of the spawn kinds point.
     */
    private static final String SPAWN_KINDS = "acme.maps/spawn-kinds@1";

    @BeforeEach
    @AfterEach
    void clearTrace() {
        System.clearProperty(ExtensionFixtures.DEFINED);
        System.clearProperty(ExtensionFixtures.INTEGRATED);
    }

    @Test
    @DisplayName("defines the host before the contributor whatever the file order, then runs the integration")
    void loadsInOrderAndIntegrates(@TempDir @NotNull final Path directory) throws IOException {
        ExtensionFixtures.jar(directory, "a-npc.jar", ExtensionFixtures.NPC, "acme.npc");
        ExtensionFixtures.jar(directory, "b-maps.jar", ExtensionFixtures.MAPS, "acme.maps", "acme.maps.api");

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            final InstalledModule npc = registry.find(NPC).orElseThrow();

            assertThat(registry.active()).hasSize(2);
            assertThat(System.getProperty(ExtensionFixtures.DEFINED)).isEqualTo("acme.maps,acme.npc,");
            assertThat(System.getProperty(ExtensionFixtures.INTEGRATED)).isEqualTo("acme.npc,");
            assertThat(npc.warnings()).isEmpty();
            assertThat(npc.integrations()).containsExactly(new InstalledModule.Integration(MAPS,
                    InstalledModule.IntegrationState.ACTIVE, Optional.empty(), 1));
            assertThat(registry.contributions()).singleElement().satisfies(contribution -> {
                assertThat(contribution.contributor()).isEqualTo(NPC);
                assertThat(contribution.point().id()).isEqualTo(SPAWN_KINDS);
                assertThat(contribution.point().type().getClassLoader()).isSameAs(classLoader(registry, MAPS));
                assertThat(contribution.extension().getClass().getClassLoader()).isSameAs(classLoader(registry,
                        NPC));
                assertThat(contribution.point().type().isInstance(contribution.extension())).isTrue();
            });
        }
    }

    @Test
    @DisplayName("without the target the contributor loads, its class loader lacks the target, and its integration "
            + "never runs")
    void loadsWithoutTarget(@TempDir @NotNull final Path directory) throws IOException {
        ExtensionFixtures.jar(directory, "npc.jar", ExtensionFixtures.NPC, "acme.npc");

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            final InstalledModule npc = registry.find(NPC).orElseThrow();

            assertThat(npc.state()).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(npc.warnings()).isEmpty();
            assertThat(npc.integrations()).containsExactly(new InstalledModule.Integration(MAPS,
                    InstalledModule.IntegrationState.INACTIVE, Optional.of("acme.maps is not installed; the "
                    + "integration with it stays off"), 0));
            assertThat(System.getProperty(ExtensionFixtures.INTEGRATED)).isNull();
            assertThat(registry.contributions()).isEmpty();
            assertThatThrownBy(() -> classLoader(registry, NPC).loadClass("acme.maps.api.SpawnKind"))
                    .isInstanceOf(ClassNotFoundException.class);
        }
    }

    @Test
    @DisplayName("refuses contributions to an undeclared point, to another major and of the wrong type, and keeps the "
            + "rest")
    void refusesMisfittingContributions(@TempDir @NotNull final Path directory) throws IOException {
        ExtensionFixtures.jar(directory, "maps.jar", ExtensionFixtures.MAPS, "acme.maps", "acme.maps.api");
        ExtensionFixtures.jar(directory, "mixed.jar", ExtensionFixtures.MIXED, "acme.mixed");

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            final InstalledModule mixed = registry.find(ModuleId.of("acme.mixed")).orElseThrow();

            assertThat(mixed.state()).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(mixed.warnings()).containsExactly(
                    "The contribution to acme.maps/spawn-kinds@2 was refused: Maps 1.0.0 offers "
                            + "acme.maps/spawn-kinds@1; update acme.mixed to a version built for it",
                    "The contribution to acme.maps/weather@1 was refused: Maps 1.0.0 declares no extension point "
                            + "acme.maps/weather@1",
                    "The contribution to acme.maps/spawn-kinds@1 was refused: it is a java.lang.String, not a "
                            + "acme.maps.api.SpawnKind");
            assertThat(mixed.integrations()).singleElement().satisfies(integration -> {
                assertThat(integration.state()).isEqualTo(InstalledModule.IntegrationState.ACTIVE);
                assertThat(integration.contributions()).isEqualTo(1);
            });
            assertThat(registry.contributions()).hasSize(1);
            assertThat(describe(registry.contributions().getFirst(), "Bram")).contains("guard");
        }
    }

    @Test
    @DisplayName("a payload type a contribution declares itself is known like one its module declares")
    void takesUpBroughtPayloads(@TempDir @NotNull final Path directory) throws IOException {
        final PayloadType camp = PayloadType.of(ModuleId.of("acme.bringer"), "camp");
        ExtensionFixtures.jar(directory, "maps.jar", ExtensionFixtures.MAPS, "acme.maps", "acme.maps.api");
        ExtensionFixtures.jar(directory, "bringer.jar", ExtensionFixtures.BRINGER, "acme.bringer");

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(registry.find(camp.module()).orElseThrow().warnings()).isEmpty();
            assertThat(registry.contributions()).hasSize(1);
            assertThat(registry.payload(camp)).get().extracting(PayloadDefinition::current)
                    .isEqualTo(new DataVersion(1));
        }
    }

    @Test
    @DisplayName("refuses an integration that throws and keeps its module loaded")
    void refusesThrowingIntegration(@TempDir @NotNull final Path directory) throws IOException {
        ExtensionFixtures.jar(directory, "maps.jar", ExtensionFixtures.MAPS, "acme.maps", "acme.maps.api");
        ExtensionFixtures.jar(directory, "thrower.jar", ExtensionFixtures.THROWER, "acme.thrower");

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            final InstalledModule thrower = registry.find(ModuleId.of("acme.thrower")).orElseThrow();

            assertThat(thrower.state()).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(thrower.warnings()).containsExactly("Its integration with Maps failed: "
                    + "java.lang.IllegalStateException: no maps for me");
            assertThat(thrower.integrations()).singleElement().extracting(InstalledModule.Integration::state)
                    .isEqualTo(InstalledModule.IntegrationState.FAILED);
            assertThat(registry.contributions()).isEmpty();
            assertThat(registry.find(MAPS)).isPresent();
        }
    }

    @Test
    @DisplayName("keeps the integration off with a warning when the target is in another version or failed")
    void keepsIntegrationOffForUnusableTarget(@TempDir @NotNull final Path directory)
            throws IOException, ClassNotFoundException {
        ExtensionFixtures.jar(directory, "maps.jar", ExtensionFixtures.MAPS, "acme.maps", "acme.maps.api");
        ExtensionFixtures.jar(directory, "future.jar", ExtensionFixtures.FUTURE, "acme.future");
        ExtensionFixtures.jar(directory, "npc.jar", ExtensionFixtures.NPC, "acme.npc");

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            final InstalledModule future = registry.find(ModuleId.of("acme.future")).orElseThrow();

            assertThat(future.warnings()).containsExactly("acme.maps is installed in version 1.0.0, outside ^2.0; "
                    + "the integration with it stays off");
            assertThatThrownBy(() -> classLoader(registry, ModuleId.of("acme.future"))
                    .loadClass("acme.maps.api.MapsApi")).isInstanceOf(ClassNotFoundException.class);
            assertThat(classLoader(registry, NPC).loadClass("acme.maps.api.MapsApi").getClassLoader())
                    .isSameAs(classLoader(registry, MAPS));
        }
        try (ModuleRegistry registry = ModuleScanner.scan(directory, null, Set.of(MAPS))) {
            final InstalledModule npc = registry.find(NPC).orElseThrow();

            assertThat(npc.state()).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(npc.warnings()).containsExactly("acme.maps failed to load; the integration with it stays off");
            assertThat(System.getProperty(ExtensionFixtures.INTEGRATED)).isEqualTo("acme.npc,");
        }
    }

    @Test
    @DisplayName("refuses a jar that bundles another module's API")
    void refusesBundledApi(@TempDir @NotNull final Path directory) throws IOException {
        ExtensionFixtures.jar(directory, "maps.jar", ExtensionFixtures.MAPS, "acme.maps", "acme.maps.api");
        ExtensionFixtures.jar(directory, "mixed.jar", ExtensionFixtures.MIXED, "acme.mixed", "acme.maps.api");

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(problems(registry, "mixed.jar")).containsExactly("The jar contains classes of the package "
                    + "acme.maps.api, the API of acme.maps; depend on the API of acme.maps with provided scope "
                    + "instead of bundling it");
            assertThat(registry.find(MAPS)).isPresent();
        }
    }

    @Test
    @DisplayName("refuses a jar that bundles a sub-package of another module's API, since an API package covers them")
    void refusesBundledApiSubPackage(@TempDir @NotNull final Path directory) throws IOException {
        ExtensionFixtures.jar(directory, "maps.jar", ExtensionFixtures.MAPS, "acme.maps", "acme.maps.api",
                "acme.maps.api.terrain");
        ExtensionFixtures.jar(directory, "mixed.jar", ExtensionFixtures.MIXED, "acme.mixed", "acme.maps.api.terrain");

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(problems(registry, "mixed.jar")).containsExactly("The jar contains classes of the package "
                    + "acme.maps.api.terrain, the API of acme.maps; depend on the API of acme.maps with provided "
                    + "scope instead of bundling it");
            assertThat(registry.find(MAPS)).isPresent();
        }
    }

    @Test
    @DisplayName("refuses a module whose API package lies inside the API package of another, and the reverse")
    void refusesOverlappingApiPackages(@TempDir @NotNull final Path directory) throws IOException {
        manifestJar(directory.resolve("a.jar"), apiManifest("acme.outer", "acme.shared.api"));
        manifestJar(directory.resolve("b.jar"), apiManifest("acme.inner", "acme.shared.api.tiles"));
        manifestJar(directory.resolve("c.jar"), apiManifest("acme.wide", "acme.shared"));
        manifestJar(directory.resolve("d.jar"), apiManifest("acme.beside", "acme.shared.apis"));

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(problems(registry, "b.jar")).containsExactly("The API package acme.shared.api.tiles overlaps "
                    + "acme.shared.api, the API of acme.outer; give the module an API package of its own");
            assertThat(problems(registry, "c.jar")).containsExactly("The API package acme.shared overlaps "
                    + "acme.shared.api, the API of acme.outer; give the module an API package of its own");
            assertThat(problems(registry, "a.jar")).noneMatch(problem -> problem.contains("API package"));
            assertThat(problems(registry, "d.jar")).noneMatch(problem -> problem.contains("API package"));
        }
    }

    @Test
    @DisplayName("guards every API package of a module, not only the first")
    void guardsEveryApiPackage(@TempDir @NotNull final Path directory) throws IOException {
        manifestJar(directory.resolve("a.jar"), apiManifest("acme.talk", "acme.talk.api", "acme.shared.speech"));
        manifestJar(directory.resolve("b.jar"), apiManifest("acme.copy", "acme.copy.api", "acme.shared.speech"));
        ExtensionFixtures.jar(directory, "c.jar", ExtensionFixtures.MAPS, "acme.maps", "acme.maps.api");
        manifestJar(directory.resolve("d.jar"), apiManifest("acme.late", "acme.late.api", "acme.maps.api"));

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(problems(registry, "b.jar")).anyMatch(problem -> problem.contains("acme.shared.speech"));
            assertThat(problems(registry, "d.jar")).anyMatch(problem -> problem.contains("acme.maps.api"));
            assertThat(problems(registry, "a.jar")).noneMatch(problem -> problem.contains("API package"));
            assertThat(registry.find(MAPS)).isPresent();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"a-claim.jar", "z-claim.jar"})
    @DisplayName("of two modules with one API package, refuses the one without classes there, whatever the file order")
    void refusesApiWithoutClasses(@NotNull final String claim, @TempDir @NotNull final Path directory)
            throws IOException {
        ExtensionFixtures.jar(directory, "maps.jar", ExtensionFixtures.MAPS, "acme.maps", "acme.maps.api");
        for (final String api : List.of("acme.maps.api", "acme.maps", "acme.maps.api.none")) {
            manifestJar(directory.resolve(claim), apiManifest("acme.claim", "acme.claim.api", api));

            try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
                assertThat(problems(registry, claim)).as(api).singleElement().asString()
                        .startsWith("The API package " + api + " ").contains("the API of acme.maps");
                assertThat(registry.find(MAPS)).as(api).hasValueSatisfying(maps ->
                        assertThat(maps.state()).isEqualTo(InstalledModule.State.ACTIVE));
            }
        }
    }

    @Test
    @DisplayName("of two modules with classes in one API package, refuses the later one in file order")
    void refusesTheLaterOfTwoWithClasses(@TempDir @NotNull final Path directory) throws IOException {
        manifestJar(directory.resolve("a.jar"), apiManifest("acme.first", "acme.shared.api"),
                "acme/shared/api/Tile.class");
        manifestJar(directory.resolve("b.jar"), apiManifest("acme.second", "acme.shared.api"),
                "acme/shared/api/Tile.class");

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(problems(registry, "a.jar")).noneMatch(problem -> problem.contains("API"));
            assertThat(problems(registry, "b.jar")).anyMatch(problem -> problem.contains(
                    "acme.shared.api is already the API of acme.first"));
        }
    }

    @Test
    @DisplayName("refuses a dependency cycle that runs through an optional dependency, naming the bridge module")
    void refusesCycleThroughOptionalDependency(@TempDir @NotNull final Path directory) throws IOException {
        manifestJar(directory.resolve("left.jar"), manifest("acme.left", new ModuleManifest.Dependency(
                ModuleId.of("acme.right"), VersionRange.parse("^1.0"), true)));
        manifestJar(directory.resolve("right.jar"), manifest("acme.right", new ModuleManifest.Dependency(
                ModuleId.of("acme.left"), VersionRange.parse("^1.0"))));

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            final String expected = "The module is part of a dependency cycle among acme.left, acme.right; optional "
                    + "dependencies count as well. Two modules that extend each other leave that to a bridge module "
                    + "that depends on both and holds the integrations with each";
            assertThat(problems(registry, "left.jar")).containsExactly(expected);
            assertThat(problems(registry, "right.jar")).containsExactly(expected);
        }
    }

    @Test
    @DisplayName("lists only the contributions of modules enabled in a project and attributes their failures")
    void filtersContributionsByProject(@TempDir @NotNull final Path directory) throws IOException {
        ExtensionFixtures.jar(directory, "maps.jar", ExtensionFixtures.MAPS, "acme.maps", "acme.maps.api");
        ExtensionFixtures.jar(directory, "npc.jar", ExtensionFixtures.NPC, "acme.npc");
        ExtensionFixtures.jar(directory, "faulty.jar", ExtensionFixtures.FAULTY, "acme.faulty");

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            final ExtensionPoint<?> point = registry.contributions().getFirst().point();
            final List<ContributionFailure> failures = new ArrayList<>();
            final ModuleId faulty = ModuleId.of("acme.faulty");
            final Extensions all = registry.extensions(List.of(MAPS, NPC, faulty), failures::add);

            assertThat(registry.extensions(List.of(MAPS), failures::add).of(point)).isEmpty();
            assertThat(registry.extensions(List.of(MAPS, NPC), failures::add).of(point))
                    .extracting(Contributed::contributor).containsExactly(NPC);
            assertThat(all.of(point)).extracting(Contributed::contributor).containsExactly(faulty, NPC);
            assertThat(describe(all.of(point).getFirst(), "Bram")).isEmpty();
            assertThat(describe(all.of(point).get(1), "Bram")).isEmpty();
            assertThat(failures).singleElement().satisfies(failure -> {
                assertThat(failure.contributor()).isEqualTo(faulty);
                assertThat(failure.point()).isEqualTo(SPAWN_KINDS);
                assertThat(failure.cause()).hasMessage("broken kind");
            });
        }
    }

    /**
     * Calls a spawn kind's {@code describe} through its interface, as the map editor would.
     *
     * @param contribution the contribution
     * @param spawn        the spawn point
     * @return the description, or empty if the kind has none or failed
     */
    @NotNull
    private static Optional<String> describe(@NotNull final Contributed<?> contribution, @NotNull final String spawn) {
        final Method describe;
        try {
            describe = contribution.point().type().getMethod("describe", String.class, ProjectDocuments.class);
        } catch (final NoSuchMethodException exception) {
            throw new IllegalStateException(exception);
        }
        return contribution.call(extension -> invoke(describe, extension, spawn));
    }

    /**
     * Invokes a method and passes on what it throws.
     *
     * @param method    the method
     * @param extension the receiver
     * @param spawn     the spawn point
     * @return the result
     */
    @Nullable
    private static String invoke(@NotNull final Method method,
                                 @NotNull final Object extension,
                                 @NotNull final String spawn) {
        try {
            return (String) method.invoke(extension, spawn, ProjectDocuments.none());
        } catch (final InvocationTargetException exception) {
            if (exception.getCause() instanceof final RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(exception.getCause());
        } catch (final IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Returns the class loader of an active module.
     *
     * @param registry the registry
     * @param id       the module id
     * @return the module's class loader
     */
    @NotNull
    private static ClassLoader classLoader(@NotNull final ModuleRegistry registry, @NotNull final ModuleId id) {
        return Objects.requireNonNull(registry.classLoader(id), id.value());
    }

    /**
     * Builds a manifest without classes behind it.
     *
     * @param id         the module id
     * @param dependency the module's one dependency
     * @return the manifest, in format version 2
     */
    @NotNull
    private static ModuleManifest manifest(@NotNull final String id,
                                           @NotNull final ModuleManifest.Dependency dependency) {
        return new ModuleManifest(2, ModuleId.of(id), SemanticVersion.parse("1.0.0"), "Test", Optional.empty(),
                VersionRange.parse("^0.1"), List.of(dependency), List.of(), "com.example.TestModule");
    }

    /**
     * Returns the manifest of a module without dependencies that declares API packages.
     *
     * @param id  the module id
     * @param api the API packages
     * @return the manifest
     */
    @NotNull
    private static ModuleManifest apiManifest(@NotNull final String id, @NotNull final String... api) {
        return new ModuleManifest(2, ModuleId.of(id), SemanticVersion.parse("1.0.0"), "Test", Optional.empty(),
                VersionRange.parse("^0.1"), List.of(), List.of(), "com.example.TestModule", Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(List.of(api)),
                Optional.empty());
    }

    /**
     * Writes a jar that holds only a manifest, and empty files in the place of classes.
     *
     * @param jar      the jar to write
     * @param manifest the manifest
     * @param classes  the entries of the classes
     * @throws IOException if the jar cannot be written
     */
    private static void manifestJar(@NotNull final Path jar, @NotNull final ModuleManifest manifest,
                                    @NotNull final String... classes) throws IOException {
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream output = new JarOutputStream(file)) {
            output.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
            output.write(manifest.toJson().getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
            for (final String name : classes) {
                output.putNextEntry(new JarEntry(name));
                output.closeEntry();
            }
        }
    }

    /**
     * Returns the problems of the module in a jar.
     *
     * @param registry the registry
     * @param file     the jar file name
     * @return the problems
     */
    @NotNull
    private static List<String> problems(@NotNull final ModuleRegistry registry, @NotNull final String file) {
        return registry.modules().stream().filter(module -> module.file().equals(file)).findFirst().orElseThrow()
                .problems();
    }
}
