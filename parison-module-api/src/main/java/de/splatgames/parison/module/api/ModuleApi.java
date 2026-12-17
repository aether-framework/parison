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

package de.splatgames.parison.module.api;

import de.splatgames.parison.module.api.version.SemanticVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import org.jetbrains.annotations.NotNull;

/**
 * Tells the version of the module API itself, the version module ranges in
 * {@link ModuleSpec#requiresHost(String)} are checked against.
 *
 * <p>The version is the version of the {@code parison-module-api} artifact on the class path, written into the
 * resource {@value #RESOURCE} by its build. A server checks every module's host range against the
 * {@linkplain #compatibilityVersion() compatibility version} before loading the module.
 *
 * <h2>Snapshots</h2>
 * A Maven development build such as {@code 0.1.0-SNAPSHOT} is a SemVer pre-release, and ranges like {@code ^0.1}
 * do not accept pre-releases. A snapshot is the release it is being built toward, though, so the compatibility
 * version drops the snapshot marker: {@code 0.1.0-SNAPSHOT} counts as {@code 0.1.0}, and {@code 1.0.0-rc.1-SNAPSHOT}
 * as {@code 1.0.0-rc.1}. Real pre-releases keep their identifiers.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleApi {

    /**
     * The resource that holds the version.
     */
    public static final String RESOURCE = "/META-INF/parison/module-api.properties";

    /**
     * The pre-release identifier of Maven development builds.
     */
    private static final String SNAPSHOT = "SNAPSHOT";

    /**
     * The version, read once.
     */
    private static final SemanticVersion VERSION = readVersion();

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ModuleApi() {
    }

    /**
     * Returns the version of the module API.
     *
     * @return the version, for example {@code 0.1.0-SNAPSHOT}
     */
    @NotNull
    public static SemanticVersion version() {
        return VERSION;
    }

    /**
     * Returns the version module host ranges are checked against: {@link #version()} without its snapshot marker.
     *
     * @return the compatibility version, for example {@code 0.1.0} for the build {@code 0.1.0-SNAPSHOT}
     */
    @NotNull
    public static SemanticVersion compatibilityVersion() {
        return withoutSnapshot(VERSION);
    }

    /**
     * Removes the snapshot marker of a Maven development build from a version.
     *
     * <p>SemVer separates pre-release identifiers by dots only, so Maven's {@code 1.0.0-rc.1-SNAPSHOT} has the
     * identifiers {@code rc} and {@code 1-SNAPSHOT}. The marker is therefore either a last identifier
     * {@code SNAPSHOT} or a {@code -SNAPSHOT} suffix of the last identifier, and both are removed.
     *
     * @param version the version
     * @return the version without the marker, or {@code version} itself if it has none
     * @throws NullPointerException if {@code version} is {@code null}
     */
    @NotNull
    public static SemanticVersion withoutSnapshot(@NotNull final SemanticVersion version) {
        final List<String> preRelease = Objects.requireNonNull(version, "version").preRelease();
        if (preRelease.isEmpty()) {
            return version;
        }
        final String last = preRelease.getLast();
        final List<String> kept;
        if (last.equals(SNAPSHOT)) {
            kept = preRelease.subList(0, preRelease.size() - 1);
        } else if (last.endsWith("-" + SNAPSHOT) && last.length() > SNAPSHOT.length() + 1) {
            final List<String> changed = new ArrayList<>(preRelease.subList(0, preRelease.size() - 1));
            changed.add(last.substring(0, last.length() - SNAPSHOT.length() - 1));
            kept = changed;
        } else {
            return version;
        }
        return new SemanticVersion(version.major(), version.minor(), version.patch(), kept);
    }

    /**
     * Reads the version from the resource.
     *
     * @return the version
     * @throws IllegalStateException if the resource is missing or holds no valid version, which means the artifact
     *                               was not built by its Maven build
     */
    @NotNull
    private static SemanticVersion readVersion() {
        try (InputStream input = ModuleApi.class.getResourceAsStream(RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("The resource " + RESOURCE + " is missing from parison-module-api");
            }
            final Properties properties = new Properties();
            properties.load(input);
            final String version = properties.getProperty("version", "");
            try {
                return SemanticVersion.parse(version);
            } catch (final IllegalArgumentException exception) {
                throw new IllegalStateException("The resource " + RESOURCE + " holds no valid version: "
                        + exception.getMessage(), exception);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("Cannot read " + RESOURCE, exception);
        }
    }
}
