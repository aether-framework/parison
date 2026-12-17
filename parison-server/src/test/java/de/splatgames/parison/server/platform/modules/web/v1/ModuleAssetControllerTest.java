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

package de.splatgames.parison.server.platform.modules.web.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.platform.modules.dev.ModuleDevUi;
import de.splatgames.parison.server.platform.modules.loading.ModuleProperties;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.loading.ModuleScanner;
import de.splatgames.parison.server.platform.modules.loading.UiJars;
import de.splatgames.parison.server.platform.modules.ui.ShellManifests;
import de.splatgames.parison.server.platform.modules.ui.UiBundle;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Calls {@link ModuleAssetController} directly, so its own refusal of encoded paths is checked even where the web
 * server's firewall would answer first.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleAssetControllerTest {

    /**
     * The directory of the test.
     */
    @TempDir
    Path directory;

    /**
     * The installed modules.
     */
    private ModuleRegistry registry;

    /**
     * The development UIs, switched off.
     */
    private ModuleDevUi devUi;

    /**
     * The controller under test.
     */
    private ModuleAssetController controller;

    /**
     * The stamp of the standard bundle.
     */
    private String stamp;

    @BeforeEach
    void install() throws IOException {
        UiJars.write(this.directory.resolve("translation.jar"), UiJars.ui(UiJars.standardFiles()),
                UiJars.standardFiles());
        this.registry = ModuleScanner.scan(this.directory, ShellManifests.load(
                new ClassPathResource("fixtures/parison-shell.json")), Set.of());
        this.devUi = ModuleDevUi.create(false, new ModuleProperties(this.directory, List.of(), Map.of(),
                "classpath:none"), this.registry, Clock.systemUTC(), false);
        this.controller = new ModuleAssetController(this.registry, this.devUi);
        this.stamp = UiBundle.jarStamp(SemanticVersion.parse("0.1.0"), UiJars.ui(UiJars.standardFiles()));
    }

    @AfterEach
    void close() {
        this.devUi.close();
        this.registry.close();
    }

    @Test
    @DisplayName("serves a file whose raw path is plain")
    void servesPlainPaths() {
        final ResponseEntity<?> response = this.request("/modules/core.translation/" + this.stamp + "/"
                + UiJars.ENTRY, UiJars.ENTRY);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst("Content-Disposition")).isEqualTo("inline");
    }

    @Test
    @DisplayName("refuses an encoded dot, slash, backslash or NUL, a backslash and a NUL, even if the path matches")
    void refusesEncodedForms() {
        final String base = "/modules/core.translation/" + this.stamp + "/";
        for (final String uri : List.of(base + "%2e/" + UiJars.ENTRY, base + "%2E/" + UiJars.ENTRY,
                base + "chunks%2fTable-9c0d1e2f.js", base + "chunks%2FTable-9c0d1e2f.js",
                base + "chunks%5cTable-9c0d1e2f.js", base + "chunks%5CTable-9c0d1e2f.js", base + UiJars.ENTRY + "%00",
                base + "chunks\\Table-9c0d1e2f.js", base + UiJars.ENTRY + "\0")) {
            final String path = uri.contains("chunks") ? UiJars.CHUNK : UiJars.ENTRY;
            assertThat(ModuleAssetController.refused(uri)).as(uri).isTrue();
            assertThatThrownBy(() -> this.request(uri, path)).as(uri).isInstanceOf(ApiException.class)
                    .extracting(exception -> ((ApiException) exception).status()).isEqualTo(HttpStatus.NOT_FOUND);
        }
        assertThat(ModuleAssetController.refused(base + "chunks/Table-9c0d1e2f.js")).isFalse();
        assertThat(ModuleAssetController.refused(base + "a%20b.js")).isFalse();
    }

    @Test
    @DisplayName("refuses an invalid module id and a stamp of another build")
    void refusesOtherModulesAndStamps() {
        assertThatThrownBy(() -> this.controller.file("Core", this.stamp, "/" + UiJars.ENTRY, null,
                new MockHttpServletRequest("GET", "/modules/Core/" + this.stamp + "/" + UiJars.ENTRY)))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> this.controller.file("core.translation", "0.1.0", "/" + UiJars.ENTRY, null,
                new MockHttpServletRequest("GET", "/modules/core.translation/0.1.0/" + UiJars.ENTRY)))
                .isInstanceOf(ApiException.class).hasMessageContaining("0.1.0");
    }

    /**
     * Asks the controller for a file as Spring would after decoding the path.
     *
     * @param uri  the raw request URI
     * @param path the decoded file path the path variable carries
     * @return the response
     */
    @NotNull
    private ResponseEntity<?> request(@NotNull final String uri, @NotNull final String path) {
        return this.controller.file("core.translation", this.stamp, "/" + path, null,
                new MockHttpServletRequest("GET", uri));
    }
}
