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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;

/**
 * Loads the shell's manifest from where the shell build put it, for the module configuration at start and for the
 * tests that scan modules against a manifest.
 *
 * <p>A manifest that does not exist, as when the server runs without the shell build, is no error: module UIs are
 * then not checked against the shell's versions, and a warning says so. A manifest that exists but cannot be read
 * or parsed means the shell build is broken and stops the start.
 *
 * <p>The class has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ShellManifest
 */
public final class ShellManifests {

    /**
     * Logs a missing manifest.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ShellManifests.class);

    /**
     * Not instantiated; the class only holds {@link #load(Resource)}.
     */
    private ShellManifests() {
        throw new AssertionError("ShellManifests is not instantiated");
    }

    /**
     * Reads the shell's manifest from a resource.
     *
     * @param resource the manifest's location, such as {@code classpath:/static/parison-shell.json}
     * @return the manifest, or {@code null} if the resource does not exist
     * @throws NullPointerException if {@code resource} is {@code null}
     * @throws IOException if the manifest exists but cannot be read
     * @throws IllegalStateException if the manifest is invalid; the message names the resource and the reason
     */
    @Nullable
    public static ShellManifest load(@NotNull final Resource resource) throws IOException {
        Objects.requireNonNull(resource, "resource");
        if (!resource.exists()) {
            LOG.warn("No shell manifest at {}; module UIs are not checked against the shell's versions",
                    resource.getDescription());
            return null;
        }
        try (InputStream input = resource.getInputStream()) {
            return ShellManifest.parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        } catch (final IllegalArgumentException exception) {
            throw new IllegalStateException("The shell manifest " + resource.getDescription() + " is invalid: "
                    + exception.getMessage() + "; rebuild the shell", exception);
        }
    }
}
