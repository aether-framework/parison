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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.version.VersionRange;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests that the built World, Characters, Dialogs and Cutscenes module jars load into the server next to the
 * modules they depend on.
 *
 * <p>The scan runs without the shell's manifest, so the only warning a UI may carry is that its library versions went
 * unchecked.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CharacterModulesLoadTest {

    /**
     * The module jars this test installs, as the build names them.
     */
    @NotNull
    private static final List<String> JARS = List.of("parison-module-translation.jar", "parison-module-map.jar",
            "parison-module-world.jar", "parison-module-npc.jar", "parison-module-dialog.jar",
            "parison-module-cutscene.jar");

    @Test
    @DisplayName("the World, Characters, Dialogs and Cutscenes modules load active, without problems, with their UIs")
    void load(@TempDir @NotNull final Path directory) throws IOException {
        install(directory);

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            for (final String id : List.of("core.world", "core.npc", "core.dialog", "core.cutscene")) {
                assertThat(registry.find(ModuleId.of(id))).hasValueSatisfying(module -> {
                    assertThat(module.problems()).as(id).isEmpty();
                    assertThat(module.warnings()).as(id).allSatisfy(warning -> assertThat(warning)
                            .startsWith("The server has no shell manifest"));
                    assertThat(module.state()).as(id).isEqualTo(InstalledModule.State.ACTIVE);
                    assertThat(module.ui()).as(id).isNotNull();
                });
            }
            assertThat(registry.active()).hasSize(JARS.size());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"a-foreign.jar", "z-foreign.jar"})
    @DisplayName("a jar that only names the characters' API package is refused, and they and the cutscenes still load")
    void foreignClaim(@NotNull final String file, @TempDir @NotNull final Path directory) throws IOException {
        install(directory);
        final ModuleManifest manifest = new ModuleManifest(2, ModuleId.of("acme.foreign"),
                SemanticVersion.parse("1.0.0"), "Foreign", Optional.empty(), VersionRange.parse("^0.1"), List.of(),
                List.of(), "acme.foreign.Foreign", Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.of(List.of("de.splatgames.parison.npc.api")),
                Optional.empty());
        try (OutputStream jar = Files.newOutputStream(directory.resolve(file));
                JarOutputStream output = new JarOutputStream(jar)) {
            output.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
            output.write(manifest.toJson().getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(registry.active()).hasSize(JARS.size());
            assertThat(registry.modules()).filteredOn(module -> module.file().equals(file)).singleElement()
                    .satisfies(module -> assertThat(module.problems()).singleElement().asString()
                            .contains("de.splatgames.parison.npc.api", "the API of core.npc"));
        }
    }

    /**
     * Copies the built module jars into a directory.
     *
     * @param directory the directory
     * @throws IOException if a jar cannot be copied
     */
    private static void install(@NotNull final Path directory) throws IOException {
        final Path built = Path.of(Objects.requireNonNull(System.getProperty("parison.test.modules"),
                "the build sets parison.test.modules"));
        for (final String jar : JARS) {
            Files.copy(built.resolve(jar), directory.resolve(jar));
        }
    }
}
