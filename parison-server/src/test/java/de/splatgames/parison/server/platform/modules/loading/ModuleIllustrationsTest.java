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
import de.splatgames.parison.server.workspace.onboarding.scribe.ScribeJar;
import java.io.IOException;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests that the scanner checks a module's illustrations against their files and refuses a module whose file breaks a
 * rule.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleIllustrationsTest {

    @Test
    @DisplayName("an active module carries its checked illustrations in declaration order")
    void loadsIllustrations(@TempDir @NotNull final Path directory) throws IOException {
        try (ModuleRegistry registry = ModuleScanner.scan(ScribeJar.build(directory, ScribeJar.WRITE_LINES))) {
            final InstalledModule scribe = registry.find(ModuleId.of("acme.scribe")).orElseThrow();

            assertThat(scribe.state()).as(scribe.problems().toString()).isEqualTo(InstalledModule.State.ACTIVE);
            assertThat(scribe.illustrations()).containsOnlyKeys("write-lines", "scribe");
            assertThat(scribe.illustrations().get("write-lines").layers()).containsExactly("pen", "line");
        }
    }

    @Test
    @DisplayName("a scene whose layer is missing from its file makes the module fail with the reason")
    void refusesAMissingLayer(@TempDir @NotNull final Path directory) throws IOException {
        final String withoutLine = ScribeJar.WRITE_LINES.replace(" data-scene=\"line\"", "");
        try (ModuleRegistry registry = ModuleScanner.scan(ScribeJar.build(directory, withoutLine))) {
            final InstalledModule scribe = registry.modules().getFirst();

            assertThat(scribe.state()).isEqualTo(InstalledModule.State.FAILED);
            assertThat(scribe.illustrations()).isEmpty();
            assertThat(scribe.problems()).containsExactly("The scene of illustration write-lines names the layer "
                    + "line, but META-INF/parison/illustrations/write-lines.svg has no element with "
                    + "data-scene=\"line\"; add the attribute to the element the step moves");
        }
    }

    @Test
    @DisplayName("a file with a script makes the module fail")
    void refusesAScript(@TempDir @NotNull final Path directory) throws IOException {
        final String scripted = ScribeJar.WRITE_LINES.replace("</svg>", "<script>alert(1)</script></svg>");
        try (ModuleRegistry registry = ModuleScanner.scan(ScribeJar.build(directory, scripted))) {
            final InstalledModule scribe = registry.modules().getFirst();

            assertThat(scribe.state()).isEqualTo(InstalledModule.State.FAILED);
            assertThat(scribe.problems().getFirst()).startsWith("The illustration "
                    + "META-INF/parison/illustrations/write-lines.svg contains the element <script>");
        }
    }
}
