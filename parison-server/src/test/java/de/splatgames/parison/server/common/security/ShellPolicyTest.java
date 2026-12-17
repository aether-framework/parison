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

package de.splatgames.parison.server.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the shell's Content-Security-Policy: only the page's own inline scripts are allowed, by their hash.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ShellPolicyTest {

    @Test
    @DisplayName("the inline import map is allowed by its hash; scripts with a source are not hashed")
    void allowsTheImportMapByHash() throws Exception {
        final String map = "{\"imports\":{\"react\":\"/assets/shared-react.js\"}}";
        final String page = "<html><head><script type=\"importmap\">" + map + "</script>"
                + "<script type=\"module\" crossorigin src=\"/assets/index.js\"></script></head></html>";
        final String hash = "sha256-" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256")
                .digest(map.getBytes(StandardCharsets.UTF_8)));
        assertThat(ShellPolicy.inlineHashes(page)).containsExactly(hash);
        assertThat(ShellPolicy.of(page)).contains("script-src 'self' '" + hash + "';")
                .contains("object-src 'none'").contains("frame-ancestors 'none'").doesNotContain("unsafe-eval");
    }

    @Test
    @DisplayName("without inline scripts only this server's scripts run")
    void selfOnly() {
        assertThat(ShellPolicy.of("<html></html>")).contains("script-src 'self';");
    }
}
