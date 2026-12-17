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

package de.splatgames.parison.server.platform.system.web.v1;

import de.splatgames.parison.server.content.history.service.HistoryProperties;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.system.dto.SystemInfo;
import de.splatgames.parison.server.platform.system.service.ModulesHash;
import de.splatgames.parison.server.platform.system.service.SystemVersion;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves the description of the running server at {@code GET /api/v1/system}.
 *
 * <p>The answer is computed once at start-up: it can only change with a new build, which means a restart. Its boot id
 * is drawn at random then, so it tells clients that the server restarted. The version and the module fingerprint
 * stay the same after a restart with the same build and jars, which is how a client tells an update from a
 * restart.
 *
 * <p>The controller is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SystemInfo
 */
@Tag(name = "System", description = "The running server.")
@RestController
@RequestMapping(path = "/api/v1/system", produces = MediaType.APPLICATION_JSON_VALUE)
public class SystemController {

    /**
     * The product name reported in every answer.
     */
    static final String PRODUCT_NAME = "Parison";

    /**
     * The answer of every request, fixed at start-up.
     */
    @NotNull
    private final SystemInfo info;

    /**
     * Creates the controller with the server's build information.
     *
     * @param buildProperties the build information, absent when the server runs without a Maven build
     * @param modules         the modules the server loaded, absent when there is no registry
     * @param history         the bounds of the content history
     * @throws NullPointerException if an argument is {@code null}
     */
    public SystemController(@NotNull final ObjectProvider<BuildProperties> buildProperties,
                            @NotNull final ObjectProvider<ModuleRegistry> modules,
                            @NotNull final HistoryProperties history) {
        Objects.requireNonNull(buildProperties, "buildProperties");
        Objects.requireNonNull(modules, "modules");
        Objects.requireNonNull(history, "history");
        final ModuleRegistry registry = modules.getIfAvailable();
        this.info = new SystemInfo(PRODUCT_NAME, SystemVersion.of(buildProperties.getIfAvailable()),
                UUID.randomUUID().toString(),
                registry == null ? ModulesHash.NONE : ModulesHash.of(registry.modules()),
                new SystemInfo.History(history.retention().toDays(), history.maxPerPath()));
    }

    /**
     * Returns the description of the running server.
     *
     * @return the product name, the server version, the boot id, the fingerprint of the modules and the bounds of
     *         the content history
     */
    @NotNull
    @Operation(
            summary = "Describes the running server",
            description = "Returns the product name, the server version, the boot id of this run, a "
                    + "fingerprint of the active modules and how long the content history is kept. Needs no "
                    + "authentication, so the shell and external tools can identify the server before signing in. "
                    + "The shell reads the values at start and checks them again later: a changed boot id means "
                    + "the server restarted, which alone needs no reload; a changed version or module fingerprint "
                    + "means Parison or a module was updated.")
    @ApiResponse(responseCode = "200", description = "The server description.")
    @GetMapping
    public SystemInfo system() {
        return this.info;
    }
}
