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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;

/**
 * Tests how the server loads the shell's manifest from a resource.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ShellManifestsTest {

    @Test
    @DisplayName("reads the manifest the shell build put on the class path")
    void readsBuiltManifest() throws IOException {
        final ClassPathResource built = new ClassPathResource("static/parison-shell.json");
        assumeTrue(built.exists(), "the shell was built");

        final ShellManifest shell = ShellManifests.load(built);

        assertThat(shell).isNotNull();
        assertThat(shell.react().major()).isEqualTo(19);
        assertThat(shell.imports()).containsKeys("react", "react-dom", "@parison/module-sdk", "@parison/ui");
    }

    @Test
    @DisplayName("a missing manifest means no shell checks")
    void missingManifestIsNull() throws IOException {
        assertThat(ShellManifests.load(new ClassPathResource("fixtures/missing.json"))).isNull();
    }

    @Test
    @DisplayName("an invalid manifest stops the start with the reason")
    void invalidManifestFails() {
        assertThatThrownBy(() -> ShellManifests.load(new ByteArrayResource("{\"formatVersion\":1}"
                .getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("The shell manifest has no imports object; rebuild the shell");
    }

    @Test
    @DisplayName("rejects a null resource")
    void rejectsNull() {
        assertThatThrownBy(() -> ShellManifests.load((Resource) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("resource");
    }
}
