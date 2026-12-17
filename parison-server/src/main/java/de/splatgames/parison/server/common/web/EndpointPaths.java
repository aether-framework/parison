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

package de.splatgames.parison.server.common.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.http.server.PathContainer;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * A set of endpoint paths a filter compares requests with, exactly as the controllers are matched.
 *
 * <p>A filter that compares {@link HttpServletRequest#getRequestURI()} with a text sees the path as the client wrote
 * it: {@code /%61pi/v1/projects} differs from {@code /api/v1/projects} there, while the container and the controllers
 * decode both to the same endpoint. This class splits and decodes the path the way Spring's request mapping does, so
 * a filter and the controller behind it always mean the same endpoint. A path that cannot be decoded matches nothing;
 * callers therefore list what they let through, never what they refuse.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EndpointPaths {

    /**
     * The patterns.
     */
    @NotNull
    @Unmodifiable
    private final List<PathPattern> patterns;

    /**
     * Creates the set.
     *
     * @param patterns the parsed patterns
     */
    private EndpointPaths(@NotNull @Unmodifiable final List<PathPattern> patterns) {
        this.patterns = patterns;
    }

    /**
     * Returns the set of the endpoints some patterns name.
     *
     * @param patterns the patterns in the form of request mappings, such as {@code /api/v1/me} for one endpoint or
     *                 {@code /api/v1/legal/**} for a path and everything below it
     * @return the set
     * @throws NullPointerException if {@code patterns} or one of them is {@code null}
     */
    @NotNull
    public static EndpointPaths of(@NotNull final String... patterns) {
        Objects.requireNonNull(patterns, "patterns");
        return new EndpointPaths(Stream.of(patterns)
                .map(pattern -> PathPatternParser.defaultInstance.parse(Objects.requireNonNull(pattern, "pattern")))
                .toList());
    }

    /**
     * Tells whether a request asks for one of the endpoints.
     *
     * @param request the request
     * @return {@code true} if a pattern matches the request's decoded path without the context path; {@code false}
     *         also for a path that cannot be decoded
     * @throws NullPointerException if {@code request} is {@code null}
     */
    public boolean contains(@NotNull final HttpServletRequest request) {
        Objects.requireNonNull(request, "request");
        final PathContainer path;
        try {
            path = ServletRequestPathUtils.parse(request).pathWithinApplication();
        } catch (final IllegalArgumentException undecodable) {
            return false;
        }
        return this.patterns.stream().anyMatch(pattern -> pattern.matches(path));
    }
}
