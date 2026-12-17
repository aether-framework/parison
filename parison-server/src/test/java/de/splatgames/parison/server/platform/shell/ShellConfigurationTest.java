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

package de.splatgames.parison.server.platform.shell;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks which paths fall back to the shell's entry page.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ShellConfigurationTest {

    @Test
    @DisplayName("paths of client-side routes are shell routes")
    void routesFallBack() {
        assertThat(ShellConfiguration.isShellRoute("")).isTrue();
        assertThat(ShellConfiguration.isShellRoute("login")).isTrue();
        assertThat(ShellConfiguration.isShellRoute("projects/01a20a21-2cc6-77fb-97e9-d8e41e2a63cc/members")).isTrue();
        assertThat(ShellConfiguration.isShellRoute("whats-new/acme.tilemap")).isTrue();
        assertThat(ShellConfiguration.isShellRoute("whats-new/core.translation-extras")).isTrue();
        assertThat(ShellConfiguration.isShellRoute("whats-new/shell")).isTrue();
    }

    @Test
    @DisplayName("the API, the OpenAPI document, Swagger UI, module files and files never fall back")
    void apiAndFilesDoNotFallBack() {
        assertThat(ShellConfiguration.isShellRoute("api")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("api/v1/unknown")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("v3/api-docs/x")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("swagger-ui/index")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("assets/index-3f9a.js")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("favicon.ico")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("whats-new/notes.txt/x.js")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("other/acme.tilemap")).isFalse();
        assertThat(ShellConfiguration.isShellRoute(".well-known/openid-configuration"))
                .as("a client probing discovery documents gets a 404, never the shell's page").isFalse();
        assertThat(ShellConfiguration.isShellRoute(".well-known/oauth-authorization-server/mcp")).isFalse();
        assertThat(ShellConfiguration.isShellRoute(".well-known/security")).isFalse();
        assertThat(ShellConfiguration.isShellRoute(".well-known")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("modules")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("modules/core.translation")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("modulesettings")).isTrue();
    }

    @Test
    @DisplayName("the development endpoints below dev/ are reserved like the module files")
    void devPathsDoNotFallBack() {
        assertThat(ShellConfiguration.isShellRoute("dev")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("dev/x")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("dev/modules/events")).isFalse();
        assertThat(ShellConfiguration.isShellRoute("developers")).isTrue();
    }
}
