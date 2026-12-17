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

package de.splatgames.parison.server.platform.system.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.loading.ModuleScanner;
import de.splatgames.parison.server.platform.modules.loading.UiJars;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests that the module fingerprint ignores restarts and sees every change of the module set.
 *
 * <p>The tests scan real module directories, so the fingerprint is computed from real jar hashes as the server does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModulesHashTest {

    @Test
    @DisplayName("a server without modules has a fixed, well-formed fingerprint")
    void emptyHasAFingerprint(@TempDir @NotNull final Path directory) throws IOException {
        assertThat(ModulesHash.NONE).matches("[0-9a-f]{64}");
        assertThat(hash(directory)).isEqualTo(ModulesHash.NONE);
    }

    @Test
    @DisplayName("scanning the same jars again, as a restart does, gives the same fingerprint")
    void restartKeepsTheFingerprint(@TempDir @NotNull final Path directory) throws IOException {
        Files.copy(UiJars.TRANSLATION, directory.resolve("translation.jar"));

        final String first = hash(directory);

        assertThat(first).matches("[0-9a-f]{64}").isNotEqualTo(ModulesHash.NONE);
        assertThat(hash(directory)).isEqualTo(first);
    }

    @Test
    @DisplayName("the file name of a jar does not matter, its content does")
    void renamingKeepsAndRebuildingChanges(@TempDir @NotNull final Path directory) throws IOException {
        final Path first = Files.createDirectory(directory.resolve("first"));
        final Path renamed = Files.createDirectory(directory.resolve("renamed"));
        final Path rebuilt = Files.createDirectory(directory.resolve("rebuilt"));
        Files.copy(UiJars.TRANSLATION, first.resolve("translation.jar"));
        Files.copy(UiJars.TRANSLATION, renamed.resolve("other-name.jar"));
        withExtraEntry(UiJars.TRANSLATION, rebuilt.resolve("translation.jar"));

        assertThat(hash(renamed)).isEqualTo(hash(first));
        assertThat(hash(rebuilt)).isNotEqualTo(hash(first));
    }

    @Test
    @DisplayName("a jar that fails to load is left out, because the browser never loads it")
    void failedModulesAreIgnored(@TempDir @NotNull final Path directory) throws IOException {
        Files.copy(UiJars.TRANSLATION, directory.resolve("translation.jar"));
        final String before = hash(directory);
        Files.writeString(directory.resolve("broken.jar"), "not a jar", StandardCharsets.UTF_8);

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(registry.modules()).extracting(InstalledModule::state)
                    .containsExactlyInAnyOrder(InstalledModule.State.ACTIVE, InstalledModule.State.FAILED);
            assertThat(ModulesHash.of(registry.modules())).isEqualTo(before);
        }
    }

    @Test
    @DisplayName("the order the modules are listed in does not matter")
    void orderDoesNotMatter(@TempDir @NotNull final Path directory) throws IOException {
        Files.copy(UiJars.TRANSLATION, directory.resolve("translation.jar"));
        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            final List<InstalledModule> reversed = new ArrayList<>(registry.modules());
            Collections.reverse(reversed);

            assertThat(ModulesHash.of(reversed)).isEqualTo(ModulesHash.of(registry.modules()));
        }
    }

    /**
     * Scans a directory and fingerprints what it finds.
     *
     * @param directory the modules directory
     * @return the fingerprint
     * @throws IOException if the directory cannot be scanned
     */
    @NotNull
    private static String hash(@NotNull final Path directory) throws IOException {
        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            return ModulesHash.of(registry.modules());
        }
    }

    /**
     * Copies a jar and adds one file, like a rebuild of the same version with another content.
     *
     * @param source the jar to copy
     * @param target the jar to write
     * @throws IOException if a jar cannot be read or written
     */
    private static void withExtraEntry(@NotNull final Path source, @NotNull final Path target) throws IOException {
        try (JarFile input = new JarFile(source.toFile()); OutputStream file = Files.newOutputStream(target);
             JarOutputStream output = new JarOutputStream(file)) {
            final Enumeration<JarEntry> entries = input.entries();
            while (entries.hasMoreElements()) {
                final JarEntry entry = entries.nextElement();
                if (entry.getName().equals("META-INF/MANIFEST.MF") || entry.getName().endsWith(".SF")
                        || entry.getName().endsWith(".RSA") || entry.getName().endsWith(".DSA")) {
                    continue;
                }
                output.putNextEntry(new JarEntry(entry.getName()));
                input.getInputStream(entry).transferTo(output);
                output.closeEntry();
            }
            output.putNextEntry(new JarEntry("rebuilt.txt"));
            output.write("a rebuild".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
    }
}
