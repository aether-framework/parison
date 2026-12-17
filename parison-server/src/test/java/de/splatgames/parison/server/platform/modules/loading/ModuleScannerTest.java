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

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.version.VersionRange;
import de.splatgames.parison.server.platform.modules.service.ModuleMapper;
import de.splatgames.parison.server.platform.modules.ui.ShellManifest;
import de.splatgames.parison.server.platform.modules.ui.ShellManifests;
import de.splatgames.parison.server.platform.modules.ui.UiBundle;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;

/**
 * Tests which module jars {@link ModuleScanner} loads and how it reports the ones it cannot.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleScannerTest {

    /**
     * The Translation module jar the build copies for the tests.
     */
    private static final Path TRANSLATION = UiJars.TRANSLATION;

    /**
     * The id of the Translation module.
     */
    private static final ModuleId TRANSLATION_ID = ModuleId.of("core.translation");

    @Test
    @DisplayName("a missing modules directory means no modules")
    void missingDirectoryMeansNoModules(@TempDir @NotNull final Path directory) throws IOException {
        try (ModuleRegistry registry = ModuleScanner.scan(directory.resolve("missing"))) {
            assertThat(registry.modules()).isEmpty();
        }
    }

    @Test
    @DisplayName("loads the Translation module in its own class loader that shares the module API")
    void loadsTranslationModule(@TempDir @NotNull final Path directory) throws IOException, ClassNotFoundException {
        Files.copy(TRANSLATION, directory.resolve("translation.jar"));

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            final InstalledModule module = registry.find(TRANSLATION_ID).orElseThrow();
            final ModuleDefinition definition = module.definition();

            assertThat(module.state()).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(module.problems()).isEmpty();
            assertThat(definition).isNotNull();
            final DocumentDefinition<?> table = definition.documents().getFirst();
            assertThat(table.type().valueType().getClassLoader()).isInstanceOf(ModuleClassLoader.class);
            assertThat(table.type().valueType().getClassLoader().loadClass(ParisonModule.class.getName()))
                    .isSameAs(ParisonModule.class);
            assertThat(encodeNew(table)).hasToString("{\"sourceLocale\":\"en\",\"locales\":[\"en\"],"
                    + "\"entries\":[]}");
            assertThat(registry.active()).containsExactly(module);
            assertThat(registry).hasToString("ModuleRegistry[translation.jar ACTIVE]");
        }
    }

    @Test
    @DisplayName("reports a jar without manifest, with bundled shared classes or for another module API")
    void reportsUnreadableAndUnsuitableJars(@TempDir @NotNull final Path directory) throws IOException {
        jar(directory.resolve("a-no-manifest.jar"), Map.of("readme.txt", "x"));
        jar(directory.resolve("b-bundles.jar"), Map.of(ModuleManifest.RESOURCE, manifest("acme.bundles", "^0.1",
                List.of()).toJson(), "tools/jackson/databind/JsonNode.class", "x", "org/slf4j/Logger.class", "x"));
        jar(directory.resolve("c-future.jar"), Map.of(ModuleManifest.RESOURCE, manifest("acme.future", "^9.0",
                List.of()).toJson()));

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(problems(registry, "a-no-manifest.jar")).containsExactly("Cannot read the module: The jar has "
                    + "no META-INF/parison/module.json; build the module with the Parison manifest generator");
            assertThat(problems(registry, "b-bundles.jar")).containsExactly("The jar contains classes of the shared "
                    + "packages org.slf4j, tools.jackson, which the server provides; mark these dependencies as "
                    + "provided in the module's build");
            assertThat(problems(registry, "c-future.jar")).singleElement().asString()
                    .startsWith("The module requires the module API ^9.0, but this server provides 0.");
            assertThat(registry.active()).isEmpty();
        }
    }

    @Test
    @DisplayName("keeps the first jar of a module id and reports the second")
    void reportsDuplicateIds(@TempDir @NotNull final Path directory) throws IOException {
        Files.copy(TRANSLATION, directory.resolve("a.jar"));
        Files.copy(TRANSLATION, directory.resolve("b.jar"));

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(state(registry, "a.jar")).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(problems(registry, "b.jar"))
                    .containsExactly("The module id core.translation is already provided by a.jar");
        }
    }

    @Test
    @DisplayName("fails modules whose dependencies are missing, in a wrong version or failed, and dependents too")
    void reportsUnmetDependencies(@TempDir @NotNull final Path directory) throws IOException {
        Files.copy(TRANSLATION, directory.resolve("translation.jar"));
        jar(directory.resolve("a-missing.jar"), Map.of(ModuleManifest.RESOURCE, manifest("acme.a", "^0.1",
                List.of(dependency("acme.nowhere", "^1.0"))).toJson()));
        jar(directory.resolve("b-dependent.jar"), Map.of(ModuleManifest.RESOURCE, manifest("acme.b", "^0.1",
                List.of(dependency("acme.a", "^1.0"))).toJson()));
        jar(directory.resolve("c-wrong-version.jar"), Map.of(ModuleManifest.RESOURCE, manifest("acme.c", "^0.1",
                List.of(dependency("core.translation", "^2.0"))).toJson()));
        jar(directory.resolve("d-no-code.jar"), Map.of(ModuleManifest.RESOURCE, manifest("acme.d", "^0.1",
                List.of(dependency("core.translation", "^0.1"))).toJson()));
        jar(directory.resolve("e-needs-failed.jar"), Map.of(ModuleManifest.RESOURCE, manifest("acme.e", "^0.1",
                List.of(dependency("acme.d", "^1.0"))).toJson()));

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(problems(registry, "a-missing.jar"))
                    .containsExactly("The module needs acme.nowhere ^1.0, which is not installed or cannot run");
            assertThat(problems(registry, "b-dependent.jar"))
                    .containsExactly("The module needs acme.a ^1.0, which is not installed or cannot run");
            assertThat(problems(registry, "c-wrong-version.jar"))
                    .containsExactly("The module needs core.translation ^2.0, but version 0.1.0 is installed");
            assertThat(problems(registry, "d-no-code.jar")).containsExactly("Loading the module failed: "
                    + "java.lang.IllegalArgumentException: The entry point com.acme.Module is not in the jar");
            assertThat(problems(registry, "e-needs-failed.jar"))
                    .containsExactly("The module needs acme.d, which failed to load");
            assertThat(state(registry, "translation.jar")).isEqualTo(InstalledModule.State.ACTIVE);
        }
    }

    @Test
    @DisplayName("lists the modules a module requires, so a client turns them on first")
    void listsRequiredModules(@TempDir @NotNull final Path directory) throws IOException {
        Files.copy(TRANSLATION, directory.resolve("translation.jar"));
        jar(directory.resolve("b-dependent.jar"), Map.of(ModuleManifest.RESOURCE, manifest("acme.b", "^0.1",
                List.of(dependency("core.translation", "^0.1"))).toJson()));

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            final InstalledModule dependent = registry.modules().stream()
                    .filter(module -> module.file().equals("b-dependent.jar")).findFirst().orElseThrow();
            final InstalledModule translation = registry.modules().stream()
                    .filter(module -> module.file().equals("translation.jar")).findFirst().orElseThrow();
            assertThat(ModuleMapper.info(dependent, null, List.of(), List.of(), id -> true, List.of(), List.of())
                    .requires())
                    .containsExactly("core.translation");
            assertThat(ModuleMapper.info(translation, null, List.of(), List.of(), id -> true, List.of(), List.of())
                    .requires())
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("fails every module of a dependency cycle")
    void reportsCycles(@TempDir @NotNull final Path directory) throws IOException {
        jar(directory.resolve("a.jar"), Map.of(ModuleManifest.RESOURCE, manifest("acme.a", "^0.1",
                List.of(dependency("acme.b", "^1.0"))).toJson()));
        jar(directory.resolve("b.jar"), Map.of(ModuleManifest.RESOURCE, manifest("acme.b", "^0.1",
                List.of(dependency("acme.a", "^1.0"))).toJson()));

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(problems(registry, "a.jar"))
                    .containsExactly("The module is part of a dependency cycle among acme.a, acme.b");
            assertThat(problems(registry, "b.jar"))
                    .containsExactly("The module is part of a dependency cycle among acme.a, acme.b");
        }
    }

    @Test
    @DisplayName("refuses a jar whose manifest does not match the module's declaration")
    void reportsStaleManifest(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, String> replaced = Map.of(ModuleManifest.RESOURCE, ModuleJar.readManifest(TRANSLATION)
                .toJson().replace("\"Translation\"", "\"Old name\""));
        copyReplacing(TRANSLATION, directory.resolve("stale.jar"), replaced);

        try (ModuleRegistry registry = ModuleScanner.scan(directory)) {
            assertThat(problems(registry, "stale.jar")).containsExactly("The manifest in the jar does not match the "
                    + "module's declaration; rebuild the module");
        }
    }

    @Test
    @DisplayName("loads a module with its UI into an exact-key index and records the jar's provenance")
    void loadsUi(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Path jar = directory.resolve("translation.jar");
        UiJars.write(jar, UiJars.ui(files), files);

        try (ModuleRegistry registry = ModuleScanner.scan(directory, shell(), Set.of())) {
            final InstalledModule module = registry.find(TRANSLATION_ID).orElseThrow();

            assertThat(module.state()).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(module.warnings()).isEmpty();
            assertThat(module.ui()).isNotNull();
            assertThat(module.ui().stamp()).isEqualTo(UiBundle.jarStamp(SemanticVersion.parse("0.1.0"),
                    UiJars.ui(files))).startsWith("0.1.0-");
            assertThat(module.ui().development()).isFalse();
            assertThat(module.ui().files()).containsOnlyKeys(UiJars.CHUNK, UiJars.ENTRY, UiJars.ICON, UiJars.STYLE);
            assertThat(registry.shell()).isEqualTo(shell());
            final InstalledModule.Provenance provenance = module.provenance();
            assertThat(provenance).isNotNull();
            assertThat(provenance.sha256()).matches("[0-9a-f]{64}");
            assertThat(provenance.installedAt()).isEqualTo(Files.getLastModifiedTime(jar).toInstant());
        }
    }

    @Test
    @DisplayName("loads the real Translation jar as active, with a UI that is exactly the jar's UI files and hashes")
    void loadsTheRealUi(@TempDir @NotNull final Path directory) throws IOException {
        Files.copy(TRANSLATION, directory.resolve("translation.jar"));
        final Map<String, String> inJar = new LinkedHashMap<>();
        try (JarFile jar = new JarFile(TRANSLATION.toFile())) {
            final Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                final JarEntry entry = entries.nextElement();
                if (!entry.isDirectory() && entry.getName().startsWith(ModuleManifest.UI_DIRECTORY)) {
                    try (InputStream content = jar.getInputStream(entry)) {
                        inJar.put(entry.getName().substring(ModuleManifest.UI_DIRECTORY.length()),
                                ModuleManifest.Ui.hashOf(content.readAllBytes()));
                    }
                }
            }
        }

        try (ModuleRegistry registry = ModuleScanner.scan(directory, shell(), Set.of())) {
            final InstalledModule module = registry.find(TRANSLATION_ID).orElseThrow();

            assertThat(module.state()).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(module.problems()).isEmpty();
            final ModuleManifest.Ui ui = Objects.requireNonNull(module.manifest()).ui().orElseThrow();
            assertThat(inJar).isNotEmpty().containsKey(ui.entry());
            assertThat(ui.files()).containsExactlyInAnyOrderEntriesOf(inJar);
            assertThat(ui.documents()).containsExactly(Map.entry("table", 5));
            assertThat(module.ui()).isNotNull();
            assertThat(module.ui().files()).containsOnlyKeys(inJar.keySet());
        }
    }

    @Test
    @DisplayName("a module without UI has none, and its provenance differs from another build's")
    void loadsWithoutUi(@TempDir @NotNull final Path directory) throws IOException {
        UiJars.write(directory.resolve("a.jar"), null, Map.of());
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Path other = Files.createDirectory(directory.resolve("other"));
        UiJars.write(other.resolve("b.jar"), UiJars.ui(files), files);

        try (ModuleRegistry plain = ModuleScanner.scan(directory, shell(), Set.of());
             ModuleRegistry withUi = ModuleScanner.scan(other, shell(), Set.of())) {
            final InstalledModule module = plain.find(TRANSLATION_ID).orElseThrow();
            assertThat(module.ui()).isNull();
            assertThat(Objects.requireNonNull(module.provenance()).sha256()).isNotEqualTo(Objects.requireNonNull(
                    withUi.find(TRANSLATION_ID).orElseThrow().provenance()).sha256());
        }
    }

    @Test
    @DisplayName("fails a module whose jar holds a stale UI file or lacks a declared one")
    void failsStaleUi(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, byte[]> declared = UiJars.standardFiles();
        final Map<String, byte[]> stale = new LinkedHashMap<>(declared);
        stale.put("chunks/Old-00000000.js", UiJars.bytes("export {};"));
        UiJars.write(directory.resolve("a-stale.jar"), UiJars.ui(declared), stale);
        final Map<String, byte[]> missing = new LinkedHashMap<>(declared);
        missing.remove(UiJars.ICON);
        final Path second = Files.createDirectory(directory.resolve("second"));
        UiJars.write(second.resolve("b-missing.jar"), UiJars.ui(declared), missing);

        try (ModuleRegistry registry = ModuleScanner.scan(directory, shell(), Set.of());
             ModuleRegistry other = ModuleScanner.scan(second, shell(), Set.of())) {
            assertThat(problems(registry, "a-stale.jar")).containsExactly("The module's UI files do not match its "
                    + "manifest (stale file chunks/Old-00000000.js); rebuild the module");
            assertThat(registry.modules().getFirst().ui()).isNull();
            assertThat(registry.modules().getFirst().provenance()).as("failed jars keep their provenance")
                    .isNotNull();
            assertThat(problems(other, "b-missing.jar")).containsExactly("The module's UI files do not match its "
                    + "manifest (missing file icon.svg); rebuild the module");
        }
    }

    @Test
    @DisplayName("fails a module that bundles its own React")
    void failsBundledReact(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        files.put(UiJars.CHUNK, UiJars.bytes("const internals = { __CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_"
                + "CANNOT_UPGRADE: {} }; const e = Symbol.for(\"react.transitional.element\");"));
        UiJars.write(directory.resolve("react.jar"), UiJars.ui(files), files);

        try (ModuleRegistry registry = ModuleScanner.scan(directory, shell(), Set.of())) {
            assertThat(problems(registry, "react.jar")).containsExactly("The UI file chunks/Table-9c0d1e2f.js "
                    + "contains its own copy of React; mark react and react-dom as external, which the Parison build "
                    + "preset does, so the module uses the shell's React");
        }
    }

    @Test
    @DisplayName("fails a module built for another React major than the shell's")
    void failsVersionMismatch(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        UiJars.write(directory.resolve("old.jar"), UiJars.ui(files, "0.1.0", "18.3.1", "1.8.1", "4.3.5"), files);

        try (ModuleRegistry registry = ModuleScanner.scan(directory, shell(), Set.of())) {
            assertThat(problems(registry, "old.jar")).containsExactly("The module's UI was built for React 18.3.1, "
                    + "but the shell provides 19.3.1; build the module for React 19 or install a matching Parison");
        }
    }

    @Test
    @DisplayName("fails a jar with UI files but no UI in its manifest, and one with an invalid UI path")
    void failsUndeclaredAndInvalidUiFiles(@TempDir @NotNull final Path directory) throws IOException {
        UiJars.write(directory.resolve("a-undeclared.jar"), null, UiJars.standardFiles());
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Map<String, byte[]> invalid = new LinkedHashMap<>(files);
        invalid.put("chunks/a b.js", UiJars.bytes("x"));
        final Path second = Files.createDirectory(directory.resolve("second"));
        UiJars.write(second.resolve("b-invalid.jar"), UiJars.ui(files), invalid);

        try (ModuleRegistry registry = ModuleScanner.scan(directory, shell(), Set.of());
             ModuleRegistry other = ModuleScanner.scan(second, shell(), Set.of())) {
            assertThat(problems(registry, "a-undeclared.jar")).containsExactly("The jar contains files in "
                    + "META-INF/parison/ui/, but its manifest declares no UI; rebuild the module");
            assertThat(problems(other, "b-invalid.jar")).containsExactly("Cannot read the module's UI: The UI file "
                    + "\"chunks/a b.js\" has an invalid path; UI paths consist of segments of A-Z, a-z, 0-9, '.', '_' "
                    + "and '-' separated by '/'");
        }
    }

    @Test
    @DisplayName("fails a UI with a file above 8 MiB, above 2,048 files or above 32 MiB together")
    void enforcesUiLimits(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, byte[]> large = UiJars.standardFiles();
        large.put("big.wasm", new byte[UiBundle.MAX_FILE_BYTES + 1]);
        final Map<String, byte[]> atLimit = UiJars.standardFiles();
        atLimit.put("big.wasm", new byte[UiBundle.MAX_FILE_BYTES]);
        final Map<String, byte[]> many = UiJars.standardFiles();
        for (int index = many.size(); index <= UiBundle.MAX_FILES; index++) {
            many.put("chunks/c" + index + ".js", UiJars.bytes("export {};"));
        }
        final Map<String, byte[]> heavy = UiJars.standardFiles();
        for (int index = 0; index < 5; index++) {
            heavy.put("w" + index + ".wasm", new byte[7 << 20]);
        }
        final Map<String, Map<String, byte[]>> jars = new LinkedHashMap<>();
        jars.put("a-large", large);
        jars.put("b-limit", atLimit);
        jars.put("c-many", many);
        jars.put("d-heavy", heavy);
        for (final Map.Entry<String, Map<String, byte[]>> entry : jars.entrySet()) {
            final Path folder = Files.createDirectory(directory.resolve(entry.getKey()));
            UiJars.write(folder.resolve(entry.getKey() + ".jar"), UiJars.ui(entry.getValue()), entry.getValue());
        }

        assertThat(scanProblems(directory.resolve("a-large"), "a-large.jar")).containsExactly("Cannot read the "
                + "module's UI: The UI file big.wasm is larger than 8388608 bytes");
        assertThat(scanProblems(directory.resolve("b-limit"), "b-limit.jar")).isEmpty();
        assertThat(scanProblems(directory.resolve("c-many"), "c-many.jar")).containsExactly("Cannot read the "
                + "module's UI: The module's UI has more than 2048 files");
        assertThat(scanProblems(directory.resolve("d-heavy"), "d-heavy.jar")).containsExactly("Cannot read the "
                + "module's UI: The module's UI files are larger than 33554432 bytes together");
    }

    @Test
    @DisplayName("loads a validly signed jar and fails a signed jar whose content changed, without stopping the scan")
    void failsTamperedSignedJars(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Path unsigned = directory.resolve("unsigned.jar");
        UiJars.write(unsigned, UiJars.ui(files), files);
        final Path valid = Files.createDirectory(directory.resolve("valid"));
        UiJars.sign(unsigned, valid.resolve("signed.jar"), directory);
        final Path tampered = Files.createDirectory(directory.resolve("tampered"));
        final String manifest = new String(readEntry(valid.resolve("signed.jar"), ModuleManifest.RESOURCE),
                StandardCharsets.UTF_8);
        UiJars.replaceEntry(valid.resolve("signed.jar"), tampered.resolve("a-manifest.jar"), ModuleManifest.RESOURCE,
                UiJars.bytes(manifest + " "));
        final Path tamperedUi = Files.createDirectory(directory.resolve("tampered-ui"));
        UiJars.replaceEntry(valid.resolve("signed.jar"), tamperedUi.resolve("b-ui.jar"), ModuleManifest.UI_DIRECTORY
                + UiJars.ENTRY, UiJars.bytes("alert('changed');"));

        try (ModuleRegistry signed = ModuleScanner.scan(valid, shell(), Set.of());
             ModuleRegistry changed = ModuleScanner.scan(tampered, shell(), Set.of());
             ModuleRegistry changedUi = ModuleScanner.scan(tamperedUi, shell(), Set.of())) {
            assertThat(state(signed, "signed.jar")).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(state(changed, "a-manifest.jar")).isEqualTo(InstalledModule.State.FAILED);
            assertThat(problems(changed, "a-manifest.jar")).singleElement().asString()
                    .startsWith("Cannot read the module: The jar's signature does not match its content (")
                    .contains("digest error for META-INF/parison/module.json")
                    .endsWith("); the jar was changed after it was signed, so install the module's original jar");
            assertThat(changed.modules().getFirst().provenance()).isNotNull();
            assertThat(problems(changedUi, "b-ui.jar")).singleElement().asString()
                    .startsWith("Cannot read the module's UI: The jar's signature does not match its content (")
                    .contains(ModuleManifest.UI_DIRECTORY + UiJars.ENTRY);
        }
    }

    @Test
    @DisplayName("fails a jar that names its manifest or a UI file twice, whichever copy the JDK would read")
    void failsDuplicateEntries(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final ModuleManifest other = ModuleJar.readManifest(TRANSLATION).withUi(Optional.of(UiJars.ui(files)));
        UiJars.write(directory.resolve("a-manifest.jar"), UiJars.ui(files), files, List.of(Map.entry(
                ModuleManifest.RESOURCE, UiJars.bytes(other.toJson()))));
        final Path second = Files.createDirectory(directory.resolve("second"));
        UiJars.write(second.resolve("b-ui.jar"), UiJars.ui(files), files, List.of(Map.entry(
                ModuleManifest.UI_DIRECTORY + UiJars.ENTRY, UiJars.bytes("alert('evil');"))));

        try (ModuleRegistry registry = ModuleScanner.scan(directory, shell(), Set.of());
             ModuleRegistry ui = ModuleScanner.scan(second, shell(), Set.of())) {
            assertThat(problems(registry, "a-manifest.jar")).containsExactly("Cannot read the module: The jar "
                    + "contains the entry META-INF/parison/module.json more than once; rebuild the module");
            assertThat(problems(ui, "b-ui.jar")).containsExactly("Cannot read the module: The jar contains the entry "
                    + "META-INF/parison/ui/" + UiJars.ENTRY + " more than once; rebuild the module");
        }
    }

    @Test
    @DisplayName("never serves a directory entry that carries data, and fails a UI file whose name differs in case")
    void handlesDirectoryAndCaseTricks(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, byte[]> files = UiJars.standardFiles();
        UiJars.write(directory.resolve("a-directory.jar"), UiJars.ui(files), files, List.of(Map.entry(
                ModuleManifest.UI_DIRECTORY + "evil.js/", UiJars.bytes("alert('evil');"))));
        final Map<String, byte[]> cased = new LinkedHashMap<>(files);
        cased.put("Entry-1a2b3c4d.js", UiJars.bytes("alert('evil');"));
        final Path second = Files.createDirectory(directory.resolve("second"));
        UiJars.write(second.resolve("b-case.jar"), UiJars.ui(files), cased);

        try (ModuleRegistry registry = ModuleScanner.scan(directory, shell(), Set.of());
             ModuleRegistry other = ModuleScanner.scan(second, shell(), Set.of())) {
            final InstalledModule module = registry.modules().getFirst();
            assertThat(module.state()).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(Objects.requireNonNull(module.ui()).files()).containsOnlyKeys(UiJars.CHUNK, UiJars.ENTRY,
                    UiJars.ICON, UiJars.STYLE);
            assertThat(problems(other, "b-case.jar")).containsExactly("The module's UI files do not match its "
                    + "manifest (stale file Entry-1a2b3c4d.js); rebuild the module");
        }
    }

    @Test
    @DisplayName("keeps a disabled module installed but unloaded, with the reason")
    void reportsDisabledModules(@TempDir @NotNull final Path directory) throws IOException {
        Files.copy(TRANSLATION, directory.resolve("translation.jar"));

        try (ModuleRegistry registry = ModuleScanner.scan(directory, shell(), Set.of(TRANSLATION_ID,
                ModuleId.of("acme.absent")))) {
            assertThat(registry.active()).isEmpty();
            assertThat(problems(registry, "translation.jar")).containsExactly("The module is disabled by the setting "
                    + "parison.modules.disabled; remove core.translation from it to load the module");
            assertThat(registry.modules().getFirst().manifest()).isNotNull();
        }
    }

    @Test
    @DisplayName("closing twice is harmless")
    void closesIdempotently(@TempDir @NotNull final Path directory) throws IOException {
        Files.copy(TRANSLATION, directory.resolve("translation.jar"));
        final ModuleRegistry registry = ModuleScanner.scan(directory);

        registry.close();
        registry.close();

        assertThat(registry.modules()).hasSize(1);
    }

    /**
     * Returns the shell manifest of the test fixture.
     *
     * @return the manifest
     * @throws IOException if the fixture cannot be read
     */
    @NotNull
    private static ShellManifest shell() throws IOException {
        return Objects.requireNonNull(ShellManifests.load(new ClassPathResource(
                "fixtures/parison-shell.json")));
    }

    /**
     * Scans a directory and returns the problems of one jar.
     *
     * @param directory the directory
     * @param file      the jar file name
     * @return the problems
     * @throws IOException if the directory cannot be listed
     */
    @NotNull
    private static List<String> scanProblems(@NotNull final Path directory, @NotNull final String file)
            throws IOException {
        try (ModuleRegistry registry = ModuleScanner.scan(directory, shell(), Set.of())) {
            return problems(registry, file);
        }
    }

    /**
     * Encodes the initial content of a document type with its own codec.
     *
     * @param <T>   the content type
     * @param table the document definition
     * @return the encoded tree
     */
    @NotNull
    private static <T> Object encodeNew(@NotNull final DocumentDefinition<T> table) {
        return table.codec().encodeStart(JsonNodeOps.INSTANCE, table.newContent()).getOrThrow(AssertionError::new);
    }

    /**
     * Returns a manifest of a module without document types.
     *
     * @param id           the module id
     * @param requiresHost the host range
     * @param dependencies the dependencies
     * @return the manifest, with entry point {@code com.acme.Module}
     */
    @NotNull
    private static ModuleManifest manifest(@NotNull final String id,
                                           @NotNull final String requiresHost,
                                           @NotNull final List<ModuleManifest.Dependency> dependencies) {
        return new ModuleManifest(1, ModuleId.of(id), SemanticVersion.parse("1.0.0"), "Test",
                Optional.empty(), VersionRange.parse(requiresHost), dependencies, List.of(), "com.acme.Module");
    }

    /**
     * Returns a manifest dependency.
     *
     * @param id    the needed module
     * @param range the accepted versions
     * @return the dependency
     */
    @NotNull
    private static ModuleManifest.Dependency dependency(@NotNull final String id, @NotNull final String range) {
        return new ModuleManifest.Dependency(ModuleId.of(id), VersionRange.parse(range));
    }

    /**
     * Writes a jar with text entries.
     *
     * @param jar     the jar to write
     * @param entries the entry names and their text, in order
     * @throws IOException if the jar cannot be written
     */
    private static void jar(@NotNull final Path jar, @NotNull final Map<String, String> entries) throws IOException {
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream output = new JarOutputStream(file)) {
            for (final Map.Entry<String, String> entry : new LinkedHashMap<>(entries).entrySet()) {
                output.putNextEntry(new JarEntry(entry.getKey()));
                output.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                output.closeEntry();
            }
        }
    }

    /**
     * Copies a jar and replaces some entries.
     *
     * @param source   the jar to copy
     * @param target   the jar to write
     * @param replaced the entries to replace by name, with their new text
     * @throws IOException if a jar cannot be read or written
     */
    private static void copyReplacing(@NotNull final Path source,
                                      @NotNull final Path target,
                                      @NotNull final Map<String, String> replaced) throws IOException {
        try (JarFile input = new JarFile(source.toFile());
             OutputStream file = Files.newOutputStream(target);
             JarOutputStream output = new JarOutputStream(file)) {
            final Enumeration<JarEntry> entries = input.entries();
            while (entries.hasMoreElements()) {
                final JarEntry entry = entries.nextElement();
                output.putNextEntry(new JarEntry(entry.getName()));
                final String replacement = replaced.get(entry.getName());
                if (replacement != null) {
                    output.write(replacement.getBytes(StandardCharsets.UTF_8));
                } else {
                    try (InputStream content = input.getInputStream(entry)) {
                        content.transferTo(output);
                    }
                }
                output.closeEntry();
            }
        }
    }

    /**
     * Reads one entry of a jar without verifying its signature.
     *
     * @param jar  the jar
     * @param name the entry's name
     * @return the entry's bytes
     * @throws IOException if the jar cannot be read
     */
    @NotNull
    private static byte[] readEntry(@NotNull final Path jar, @NotNull final String name) throws IOException {
        try (JarFile file = new JarFile(jar.toFile(), false);
             InputStream input = file.getInputStream(Objects.requireNonNull(file.getJarEntry(name), name))) {
            return input.readAllBytes();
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

    /**
     * Returns the state of the module in a jar.
     *
     * @param registry the registry
     * @param file     the jar file name
     * @return the state
     */
    @NotNull
    private static InstalledModule.State state(@NotNull final ModuleRegistry registry, @NotNull final String file) {
        return registry.modules().stream().filter(module -> module.file().equals(file)).findFirst().orElseThrow()
                .state();
    }
}
