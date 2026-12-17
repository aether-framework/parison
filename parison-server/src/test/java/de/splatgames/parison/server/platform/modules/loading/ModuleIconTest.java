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

import de.splatgames.parison.module.api.ModuleId;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Checks which SVG files {@link ModuleIcon} accepts as a module's icon, and that the scanner refuses a module whose
 * icon it refuses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleIconTest {

    /**
     * A plain icon as icon editors export it: shapes, a group, a gradient and a reference into the file.
     */
    static final String PLAIN = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" "
            + "viewBox=\"0 0 24 24\">\n"
            + "  <!-- a quest scroll -->\n"
            + "  <title>Quests</title>\n"
            + "  <defs><linearGradient id=\"g\"><stop offset=\"0\" stop-color=\"#000\"/></linearGradient>"
            + "<path id=\"p\" d=\"M4 4h16v16H4z\"/></defs>\n"
            + "  <g fill=\"url(#g)\" style=\"fill: url('#g')\"><use xlink:href=\"#p\"/><circle cx=\"12\" cy=\"12\" "
            + "r=\"3\"/></g>\n"
            + "</svg>\n";

    @Test
    @DisplayName("accepts a plain icon and keeps its bytes, hash and stamp")
    void acceptsPlainIcons() {
        final ModuleIcon icon = ModuleIcon.check(bytes(PLAIN));

        assertThat(icon.size()).isEqualTo(bytes(PLAIN).length);
        assertThat(icon.hash()).startsWith("sha256-");
        assertThat(icon.stamp()).matches("[0-9a-f]{8}");
        assertThat(ModuleIcon.check(bytes(PLAIN)).stamp()).isEqualTo(icon.stamp());
        assertThat(ModuleIcon.check(bytes(PLAIN.replace("r=\"3\"", "r=\"4\""))).stamp()).isNotEqualTo(icon.stamp());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"/>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><rect onClick=\"alert(1)\"/></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><foreignObject><div xmlns=\"http://www.w3.org/1999/xhtml\"/>"
                + "</foreignObject></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><image href=\"https://example.com/a.png\"/></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\">"
                + "<use xlink:href=\"https://example.com/a.svg#x\"/></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><use href=\"other.svg#x\"/></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><rect fill=\"url(https://example.com/x)\"/></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><rect style=\"fill:url( //example.com/x )\"/></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><rect style=\"@import 'x.css'\"/></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><style>rect{fill:red}</style></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><a href=\"#x\"><rect/></a></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><set attributeName=\"fill\" to=\"red\"/></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><rect fill=\"java&#x09;script:x\"/></svg>",
        "<?xml-stylesheet href=\"https://example.com/a.css\"?><svg xmlns=\"http://www.w3.org/2000/svg\"/>",
        "<!DOCTYPE svg [<!ENTITY x \"y\">]><svg xmlns=\"http://www.w3.org/2000/svg\"/>",
        "<!DOCTYPE svg SYSTEM \"file:///etc/passwd\"><svg xmlns=\"http://www.w3.org/2000/svg\"/>",
        "<svg/>",
        "<g xmlns=\"http://www.w3.org/2000/svg\"/>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:inkscape=\"http://www.inkscape.org/namespaces/inkscape\" "
                + "inkscape:version=\"1.3\"/>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><rect>",
        "not xml",
    })
    @DisplayName("refuses scripts, handlers, embedded content, external references, entities and foreign markup")
    void refusesUnsafeIcons(@NotNull final String svg) {
        assertThatThrownBy(() -> ModuleIcon.check(bytes(svg))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(ModuleIcon.ENTRY);
    }

    @Test
    @DisplayName("refuses an icon above the size limit and names the limit")
    void refusesLargeIcons() {
        final String large = "<svg xmlns=\"http://www.w3.org/2000/svg\">" + "<rect/>".repeat(ModuleIcon.MAX_BYTES)
                + "</svg>";

        assertThatThrownBy(() -> ModuleIcon.check(bytes(large))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(String.valueOf(ModuleIcon.MAX_BYTES));
    }

    @Test
    @DisplayName("a module whose icon has a script fails at scan with the reason; a plain icon is kept")
    void scannerChecksIcons(@TempDir @NotNull final Path directory) throws IOException {
        final Path refused = directory.resolve("refused");
        final Path accepted = directory.resolve("accepted");
        final Path none = directory.resolve("none");
        Files.createDirectories(refused);
        Files.createDirectories(accepted);
        Files.createDirectories(none);
        UiJars.write(refused.resolve("a.jar"), null, Map.of(), List.of(Map.entry(ModuleIcon.ENTRY,
                bytes("<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(document.cookie)</script></svg>"))));
        UiJars.write(accepted.resolve("a.jar"), null, Map.of(), List.of(Map.entry(ModuleIcon.ENTRY, bytes(PLAIN))));
        UiJars.write(none.resolve("a.jar"), null, Map.of());
        final ModuleId id = ModuleId.of("core.translation");

        try (ModuleRegistry registry = ModuleScanner.scan(refused)) {
            final InstalledModule module = registry.modules().getFirst();
            assertThat(module.state()).isEqualTo(InstalledModule.State.FAILED);
            assertThat(module.icon()).isNull();
            assertThat(module.problems()).singleElement().asString().startsWith("Cannot use the module's icon: ")
                    .contains("<script>");
        }
        try (ModuleRegistry registry = ModuleScanner.scan(accepted)) {
            final InstalledModule module = registry.find(id).orElseThrow();
            assertThat(module.state()).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(module.icon()).isNotNull();
            assertThat(module.icon().size()).isEqualTo(bytes(PLAIN).length);
        }
        try (ModuleRegistry registry = ModuleScanner.scan(none)) {
            assertThat(registry.find(id).orElseThrow().icon()).isNull();
        }
    }

    /**
     * Encodes a text as UTF-8.
     *
     * @param text the text
     * @return its bytes
     */
    @NotNull
    private static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
