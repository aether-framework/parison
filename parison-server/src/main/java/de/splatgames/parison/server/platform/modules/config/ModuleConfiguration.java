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

package de.splatgames.parison.server.platform.modules.config;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.server.platform.modules.dev.ModuleDevUi;
import de.splatgames.parison.server.platform.modules.loading.ModuleProperties;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.loading.ModuleScanner;
import de.splatgames.parison.server.platform.modules.ui.ShellManifest;
import de.splatgames.parison.server.platform.modules.ui.ShellManifests;
import java.io.IOException;
import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ResourceLoader;

/**
 * Loads the installed modules when the server starts and releases them when it stops, and sets up the development
 * UIs.
 *
 * <p>At start the shell's manifest is read from {@code parison.modules.shell-manifest}; module UIs are checked against
 * its versions. A missing manifest, as when the server runs without the shell build, skips those checks with a
 * warning per module; a manifest that exists but cannot be read stops the start, because the shell build is broken.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleScanner
 * @see ModuleDevUi
 * @see ShellManifests
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ModuleProperties.class)
public class ModuleConfiguration {

    /**
     * Logs unknown disabled ids.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ModuleConfiguration.class);

    /**
     * Creates the configuration; Spring instantiates it while scanning components.
     */
    public ModuleConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Scans the modules directory and loads its modules.
     *
     * @param properties the module configuration
     * @param resources  resolves the location of the shell's manifest
     * @return the registry; Spring closes it when the server stops
     * @throws IOException if the modules directory exists but cannot be listed, or the shell's manifest exists but
     *                     cannot be read
     * @throws IllegalStateException if the shell's manifest is invalid
     */
    @NotNull
    @Bean(destroyMethod = "close")
    public ModuleRegistry moduleRegistry(@NotNull final ModuleProperties properties,
                                         @NotNull final ResourceLoader resources) throws IOException {
        final ShellManifest shell = ShellManifests.load(resources.getResource(properties.shellManifest()));
        return ModuleScanner.scan(properties.directory(), shell, disabled(properties));
    }

    /**
     * Sets up the module UIs served from local folders in development mode.
     *
     * @param properties  the module configuration
     * @param registry    the installed modules
     * @param environment tells whether development mode is on
     * @param clock       the source of the development stamps
     * @return the development UIs, serving nothing outside development mode; Spring closes them when the server stops
     * @throws IOException if a development folder cannot be resolved or watched
     * @throws IllegalStateException if development mode is on and a development folder is invalid or lies inside the
     *                               modules directory
     */
    @NotNull
    @Bean(destroyMethod = "close")
    public ModuleDevUi moduleDevUi(@NotNull final ModuleProperties properties,
                                   @NotNull final ModuleRegistry registry,
                                   @NotNull final Environment environment,
                                   @NotNull final Clock clock) throws IOException {
        return ModuleDevUi.create(ModuleDevUi.enabled(environment), properties, registry, clock, true);
    }

    /**
     * Returns the ids of the disabled modules, ignoring invalid ones with a warning.
     *
     * @param properties the module configuration
     * @return the valid ids
     */
    @NotNull
    private static Set<ModuleId> disabled(@NotNull final ModuleProperties properties) {
        final Set<ModuleId> ids = new LinkedHashSet<>();
        for (final String text : properties.disabled()) {
            final String trimmed = text.strip();
            if (ModuleId.isValid(trimmed)) {
                ids.add(ModuleId.of(trimmed));
            } else if (!trimmed.isEmpty()) {
                LOG.warn("Ignoring \"{}\" in parison.modules.disabled: it is not a valid module id", trimmed);
            }
        }
        return ids;
    }
}
