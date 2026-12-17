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

package de.splatgames.parison.server.platform.modules.ui;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import de.splatgames.parison.server.platform.modules.loading.UiJars;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the checks {@link UiBundle} runs on a module's UI files and the index it builds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UiBundleTest {

    /**
     * The module of every bundle under test.
     */
    private static final ModuleId MODULE = ModuleId.of("core.translation");

    /**
     * The shell of the test fixture.
     */
    private static final ShellManifest SHELL = new ShellManifest(1, SemanticVersion.parse("0.1.0"),
            SemanticVersion.parse("19.3.1"), SemanticVersion.parse("1.8.1"), SemanticVersion.parse("4.3.5"),
            new TreeMap<>(), "sha256-47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=");

    /**
     * The definition of React's internals, as React's own build contains it.
     */
    private static final String REACT_COPY = "var ReactSharedInternals = { "
            + "__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE: {} }; "
            + "var REACT_ELEMENT_TYPE = Symbol.for(\"react.transitional.element\");";

    @Test
    @DisplayName("indexes exactly the declared files with their content types, hashes and URLs")
    void indexesDeclaredFiles() {
        final Map<String, byte[]> files = UiJars.standardFiles();

        final UiBundle.Checked checked = check(UiJars.ui(files), files, SHELL);

        assertThat(checked.problems()).isEmpty();
        assertThat(checked.warnings()).isEmpty();
        final UiBundle bundle = checked.bundle();
        assertThat(bundle).isNotNull();
        assertThat(bundle.files().keySet()).containsExactly(UiJars.CHUNK, UiJars.ENTRY, UiJars.ICON, UiJars.STYLE);
        assertThat(bundle.find(UiJars.ENTRY).contentType()).isEqualTo("text/javascript;charset=utf-8");
        assertThat(bundle.find(UiJars.STYLE).contentType()).isEqualTo("text/css;charset=utf-8");
        assertThat(bundle.find(UiJars.ICON).contentType()).isEqualTo("image/svg+xml");
        assertThat(bundle.find(UiJars.ENTRY).script()).isTrue();
        assertThat(bundle.find(UiJars.ICON).script()).isFalse();
        assertThat(bundle.find("missing.js")).isNull();
        assertThat(bundle.find("/" + UiJars.ENTRY)).as("exact keys only").isNull();
        assertThat(bundle.find(UiJars.CHUNK).hash())
                .isEqualTo(ModuleManifest.Ui.hashOf(files.get(UiJars.CHUNK)));
        assertThat(bundle.info()).isEqualTo(new ModuleInfo.Ui("/modules/core.translation/0.1.0/entry-1a2b3c4d.js",
                List.of("/modules/core.translation/0.1.0/style-5e6f7a8b.css"), "0.1.0", false, Map.of("table", 5)));
        assertThat(bundle).hasToString("UiBundle[core.translation 0.1.0, 4 files]");
    }

    @Test
    @DisplayName("refuses a stale file, a missing file and a changed file, naming each")
    void refusesFilesThatDoNotMatchTheManifest() {
        final Map<String, byte[]> declared = UiJars.standardFiles();
        final Map<String, byte[]> present = new LinkedHashMap<>(declared);
        present.put("chunks/Old-00000000.js", UiJars.bytes("export {};"));
        present.remove(UiJars.ICON);
        present.put(UiJars.CHUNK, UiJars.bytes("export const Table = () => 1;"));

        final UiBundle.Checked checked = check(UiJars.ui(declared), present, SHELL);

        assertThat(checked.bundle()).isNull();
        assertThat(checked.problems()).containsExactly("The module's UI files do not match its manifest (stale file "
                + "chunks/Old-00000000.js, changed file chunks/Table-9c0d1e2f.js, missing file icon.svg); rebuild the "
                + "module");
    }

    @Test
    @DisplayName("refuses a file type outside the content-type table")
    void refusesUnknownTypes() {
        final Map<String, byte[]> files = UiJars.standardFiles();
        files.put("page.html", UiJars.bytes("<script>alert(1)</script>"));

        final UiBundle.Checked checked = check(UiJars.ui(files), files, SHELL);

        assertThat(checked.problems()).containsExactly("The UI file page.html has a type the server does not serve; "
                + "allowed are .js, .mjs, .css, .json, .map, .svg, .png, .webp, .avif, .woff2 and .wasm");
    }

    @Test
    @DisplayName("refuses a script with its own React and only warns about react-is")
    void detectsBundledReact() {
        final Map<String, byte[]> files = UiJars.standardFiles();
        files.put(UiJars.CHUNK, UiJars.bytes(REACT_COPY));
        files.put("chunks/is-11111111.js", UiJars.bytes("var t = Symbol.for(\"react.transitional.element\");"));

        final UiBundle.Checked checked = check(UiJars.ui(files), files, SHELL);

        assertThat(checked.problems()).containsExactly("The UI file chunks/Table-9c0d1e2f.js contains its own copy "
                + "of React; mark react and react-dom as external, which the Parison build preset does, so the "
                + "module uses the shell's React");
        assertThat(checked.warnings()).containsExactly("The UI file chunks/is-11111111.js contains "
                + "react.transitional.element, as react-is does; if the module bundles React, the shell refuses to "
                + "load it");
    }

    @Test
    @DisplayName("refuses React 19 by the definition of its internals in every form a build writes it")
    void detectsReactInternalsDefinitions() {
        final String element = "var e = Symbol.for(\"react.transitional.element\");";
        for (final String definition : List.of(
                "exports.__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE=V;",
                "exports.__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE = ReactSharedInternals;",
                "var x = {\"__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE\" : {}};",
                "var y = {__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE\n:{}};")) {
            final Map<String, byte[]> files = UiJars.standardFiles();
            files.put(UiJars.CHUNK, UiJars.bytes(element + definition));

            assertThat(check(UiJars.ui(files), files, SHELL).problems()).as(definition).singleElement().asString()
                    .contains("contains its own copy of React");
        }
    }

    @Test
    @DisplayName("only warns about a script that reads React's internals next to react-is, as libraries do")
    void warnsAboutReadersOfReactInternals() {
        for (final String reader : List.of(
                "var i = React.__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE;",
                "f(React.__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE, 1);",
                "if (a.__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE == null) {}",
                "if (a.__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE === b) {}",
                "var s = \"__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE\";")) {
            final Map<String, byte[]> files = UiJars.standardFiles();
            files.put(UiJars.CHUNK, UiJars.bytes("var t = Symbol.for('react.transitional.element');" + reader));

            final UiBundle.Checked checked = check(UiJars.ui(files), files, SHELL);

            assertThat(checked.problems()).as(reader).isEmpty();
            assertThat(checked.warnings()).as(reader).singleElement().asString()
                    .contains("as react-is does");
        }
    }

    @Test
    @DisplayName("refuses a bundled React 18 by its element symbol and its secret internals")
    void detectsLegacyReact() {
        final Map<String, byte[]> files = UiJars.standardFiles();
        files.put(UiJars.CHUNK, UiJars.bytes("var a = Symbol.for(\"react.element\");"
                + "exports.__SECRET_INTERNALS_DO_NOT_USE_OR_YOU_WILL_BE_FIRED = W;"));
        final Map<String, byte[]> symbolOnly = UiJars.standardFiles();
        symbolOnly.put(UiJars.CHUNK, UiJars.bytes("var a = Symbol.for(\"react.element\");"));

        assertThat(check(UiJars.ui(files), files, SHELL).problems()).singleElement().asString()
                .contains("contains its own copy of React");
        assertThat(check(UiJars.ui(symbolOnly), symbolOnly, SHELL).problems()).isEmpty();
    }

    @Test
    @DisplayName("a jar's stamp is the version and a fingerprint that changes with every file but not with order")
    void stampsJarsByVersionAndFiles() {
        final Map<String, byte[]> files = UiJars.standardFiles();
        final Map<String, byte[]> changed = UiJars.standardFiles();
        changed.put(UiJars.CHUNK, UiJars.bytes("export const Table = () => 2;\n"));
        final Map<String, byte[]> reordered = new LinkedHashMap<>();
        files.keySet().stream().toList().reversed().forEach(path -> reordered.put(path, files.get(path)));
        final SemanticVersion version = SemanticVersion.parse("0.1.0");

        final String stamp = UiBundle.jarStamp(version, UiJars.ui(files));

        assertThat(stamp).matches("0\\.1\\.0-[0-9a-f]{8}");
        assertThat(UiBundle.jarStamp(version, UiJars.ui(reordered))).isEqualTo(stamp);
        assertThat(UiBundle.jarStamp(version, UiJars.ui(changed))).isNotEqualTo(stamp);
        assertThat(UiBundle.jarStamp(SemanticVersion.parse("0.1.1"), UiJars.ui(files)))
                .isEqualTo("0.1.1-" + stamp.substring("0.1.0-".length()));
    }

    @Test
    @DisplayName("React's internals in a stylesheet are no script and are not scanned")
    void scansScriptsOnly() {
        final Map<String, byte[]> files = UiJars.standardFiles();
        files.put(UiJars.STYLE, UiJars.bytes("/* " + REACT_COPY + " */"));

        assertThat(check(UiJars.ui(files), files, SHELL).problems()).isEmpty();
    }

    @Test
    @DisplayName("refuses a newer SDK than the host's")
    void refusesNewerSdk() {
        final Map<String, byte[]> files = UiJars.standardFiles();

        final UiBundle.Checked checked = check(UiJars.ui(files, "0.2.0", "19.3.1", "1.8.1", "4.3.5"), files, SHELL);

        assertThat(checked.problems()).containsExactly("The module's UI was built with the SDK 0.2.0, which is newer "
                + "than this server's 0.1.0; install a newer Parison or build the module with this SDK");
    }

    @Test
    @DisplayName("refuses a newer React minor and accepts an older one or a newer patch")
    void checksReactMinor() {
        final Map<String, byte[]> files = UiJars.standardFiles();

        assertThat(check(UiJars.ui(files, "0.1.0", "19.4.0", "1.8.1", "4.3.5"), files, SHELL).problems())
                .containsExactly("The module's UI was built for React 19.4.0, which is newer than the shell's 19.3.1; "
                        + "build it against React 19.3 or install a newer Parison");
        assertThat(check(UiJars.ui(files, "0.1.0", "19.2.9", "1.8.1", "4.3.5"), files, SHELL).problems()).isEmpty();
        assertThat(check(UiJars.ui(files, "0.1.0", "19.3.7", "1.8.1", "4.3.5"), files, SHELL).problems()).isEmpty();
    }

    @Test
    @DisplayName("refuses another major of React, Radix UI or Tailwind CSS")
    void refusesOtherMajors() {
        final Map<String, byte[]> files = UiJars.standardFiles();

        assertThat(check(UiJars.ui(files, "0.1.0", "18.3.1", "2.0.0", "3.4.0"), files, SHELL).problems())
                .containsExactly(
                        "The module's UI was built for React 18.3.1, but the shell provides 19.3.1; build the module "
                                + "for React 19 or install a matching Parison",
                        "The module's UI was built for Radix UI 2.0.0, but the shell provides 1.8.1; build the module "
                                + "for Radix UI 1 or install a matching Parison",
                        "The module's UI was built for Tailwind CSS 3.4.0, but the shell provides 4.3.5; build the "
                                + "module for Tailwind CSS 4 or install a matching Parison");
    }

    @Test
    @DisplayName("warns about another Tailwind CSS minor")
    void warnsAboutTailwindMinor() {
        final Map<String, byte[]> files = UiJars.standardFiles();

        final UiBundle.Checked checked = check(UiJars.ui(files, "0.1.0", "19.3.1", "1.9.0", "4.4.0"), files, SHELL);

        assertThat(checked.problems()).isEmpty();
        assertThat(checked.warnings()).containsExactly("The module's styles were compiled with Tailwind CSS 4.4.0, "
                + "the shell's with 4.3.5; utilities may differ in details until the module is rebuilt");
    }

    @Test
    @DisplayName("without a shell manifest only the SDK is checked, with a warning")
    void skipsShellChecksWithoutManifest() {
        final Map<String, byte[]> files = UiJars.standardFiles();

        final UiBundle.Checked checked = check(UiJars.ui(files, "0.1.0", "18.0.0", "1.8.1", "4.3.5"), files, null);

        assertThat(checked.problems()).isEmpty();
        assertThat(checked.warnings()).containsExactly("The server has no shell manifest (parison-shell.json), so the "
                + "React, Radix UI and Tailwind CSS versions of the module's UI were not checked");
    }

    @Test
    @DisplayName("the content-type table is fixed and case-sensitive")
    void mapsContentTypes() {
        assertThat(UiBundle.contentTypeOf("a.mjs")).isEqualTo("text/javascript;charset=utf-8");
        assertThat(UiBundle.contentTypeOf("a.json")).isEqualTo("application/json");
        assertThat(UiBundle.contentTypeOf("a.js.map")).isEqualTo("application/json");
        assertThat(UiBundle.contentTypeOf("fonts/a.woff2")).isEqualTo("font/woff2");
        assertThat(UiBundle.contentTypeOf("a.wasm")).isEqualTo("application/wasm");
        assertThat(UiBundle.contentTypeOf("a.png")).isEqualTo("image/png");
        assertThat(UiBundle.contentTypeOf("a.webp")).isEqualTo("image/webp");
        assertThat(UiBundle.contentTypeOf("a.avif")).isEqualTo("image/avif");
        assertThat(UiBundle.contentTypeOf("a.JS")).isNull();
        assertThat(UiBundle.contentTypeOf("a.html")).isNull();
        assertThat(UiBundle.contentTypeOf("dir.js/README")).isNull();
    }

    /**
     * Checks files as the scanner does for a jar.
     *
     * @param ui    the manifest's UI section
     * @param files the files found
     * @param shell the shell's manifest, or {@code null}
     * @return the outcome
     */
    @NotNull
    private static UiBundle.Checked check(@NotNull final ModuleManifest.Ui ui,
                                          @NotNull final Map<String, byte[]> files,
                                          @Nullable final ShellManifest shell) {
        return UiBundle.check(MODULE, ui, files, shell, "0.1.0", false);
    }
}
