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

package de.splatgames.parison.server.platform.system.service;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.boot.info.BuildProperties;

/**
 * Derives the version the server reports from its build information.
 *
 * <p>The Maven build writes {@code META-INF/build-info.properties}, from which Spring Boot creates
 * {@link BuildProperties}. A server started without that file, for example from an IDE before the first Maven build,
 * has none; it then reports {@value #UNKNOWN} instead of failing, because the version is informative only.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SystemVersion {

    /**
     * The version reported when no build information is available.
     */
    public static final String UNKNOWN = "unknown";

    /**
     * Prevents instantiation; the class only offers {@link #of(BuildProperties)}.
     */
    private SystemVersion() {
    }

    /**
     * Returns the version recorded in the build information.
     *
     * @param buildProperties the build information, or {@code null} if the server has none
     * @return the build version, for example {@code 0.1.0}, or {@value #UNKNOWN} if
     *         {@code buildProperties} is {@code null} or carries no version
     */
    @NotNull
    @Contract(pure = true)
    public static String of(@Nullable final BuildProperties buildProperties) {
        if (buildProperties == null) {
            return UNKNOWN;
        }
        final String version = buildProperties.getVersion();
        return version == null || version.isBlank() ? UNKNOWN : version;
    }
}
