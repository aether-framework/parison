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

import de.splatgames.parison.module.api.version.SemanticVersion;
import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Tests how the server parses the shell's {@code parison-shell.json}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ShellManifestTest {

    @Test
    @DisplayName("reads the versions and the import map and ignores unknown fields")
    void readsFixture() throws IOException {
        final ShellManifest shell = ShellManifests.load(new ClassPathResource(
                "fixtures/parison-shell.json"));

        assertThat(shell).isNotNull();
        assertThat(shell.formatVersion()).isEqualTo(1);
        assertThat(shell.sdk()).isEqualTo(SemanticVersion.parse("0.1.0"));
        assertThat(shell.react()).isEqualTo(SemanticVersion.parse("19.3.1"));
        assertThat(shell.radix()).isEqualTo(SemanticVersion.parse("1.8.1"));
        assertThat(shell.tailwindcss()).isEqualTo(SemanticVersion.parse("4.3.5"));
        assertThat(shell.imports()).containsEntry("react", "/assets/shared-react-CCCCCCCC.js").hasSize(5);
        assertThat(shell.imports().firstKey()).isEqualTo("@parison/module-sdk");
        assertThat(shell.importMapSha256()).isEqualTo("sha256-47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=");
    }

    @Test
    @DisplayName("refuses a newer format, a missing version and text that is not JSON")
    void refusesInvalidManifests() {
        assertThatThrownBy(() -> ShellManifest.parse("{\"formatVersion\":2,\"imports\":{},\"sdk\":\"0.1.0\","
                + "\"react\":\"19.3.1\",\"radix\":\"1.8.1\",\"tailwindcss\":\"4.3.5\",\"importMapSha256\":\"x\"}"))
                .hasMessage("The shell manifest has format version 2, but this server reads format versions 1 to 1");
        assertThatThrownBy(() -> ShellManifest.parse("{\"formatVersion\":1,\"imports\":{},\"sdk\":\"0.1.0\"}"))
                .hasMessage("The shell manifest has no text field react");
        assertThatThrownBy(() -> ShellManifest.parse("{\"formatVersion\":1,\"imports\":{},\"sdk\":\"next\"}"))
                .hasMessage("The shell manifest's sdk \"next\" is not a semantic version");
        assertThatThrownBy(() -> ShellManifest.parse("{\"formatVersion\":1,\"imports\":{\"react\":1}}"))
                .hasMessage("The shell manifest maps react to a value that is not text");
        assertThatThrownBy(() -> ShellManifest.parse("[]")).hasMessage("The shell manifest is not a JSON object");
        assertThatThrownBy(() -> ShellManifest.parse("{")).hasMessageStartingWith("The shell manifest is not valid "
                + "JSON");
    }
}
