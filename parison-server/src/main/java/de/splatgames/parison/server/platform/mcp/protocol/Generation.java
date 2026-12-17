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


package de.splatgames.parison.server.platform.mcp.protocol;

import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The two generations of the Model Context Protocol that {@code /mcp} serves, and which one a request belongs to.
 *
 * <p>The protocol's revision 2026-07-28 has no handshake and no sessions: every request names its version in
 * {@code params._meta} and in the {@code MCP-Protocol-Version} header. The revisions up to 2025-11-25 open with
 * {@code initialize}, name the version agreed there in the header of later requests, or, the oldest of them, in no
 * header at all. One endpoint serves both, statelessly, and decides per request:
 * <ol>
 *   <li>a version in {@code params._meta} means {@link #MODERN};</li>
 *   <li>{@code initialize} means {@link #LEGACY};</li>
 *   <li>a modern version in the header means {@link #MODERN}, any other version in the header {@link #LEGACY};</li>
 *   <li>a method only the modern revision has ({@code server/discover}, {@code subscriptions/listen}) means
 *       {@link #MODERN}, so its client learns what is missing;</li>
 *   <li>anything else means {@link #LEGACY}, the generation of clients that send no version at all.</li>
 * </ol>
 * A body that is not JSON-RPC goes to {@link #MODERN}, whose answer is the protocol's parse error.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum Generation {

    /**
     * Revision 2026-07-28: stateless, version and capabilities on every request.
     */
    MODERN,

    /**
     * Revisions 2025-03-26 to 2025-11-25, served without sessions.
     */
    LEGACY;

    /**
     * The revisions of the modern generation this server speaks.
     */
    @NotNull
    public static final Set<String> MODERN_VERSIONS = Set.of("2026-07-28");

    /**
     * The revisions of the legacy generation this server speaks, newest first in {@link #LATEST_LEGACY}.
     */
    @NotNull
    public static final Set<String> LEGACY_VERSIONS = Set.of("2025-11-25", "2025-06-18", "2025-03-26");

    /**
     * The legacy revision offered to a client that asks for one this server does not speak.
     */
    @NotNull
    public static final String LATEST_LEGACY = "2025-11-25";

    /**
     * The methods only the modern generation has.
     */
    @NotNull
    private static final Set<String> MODERN_ONLY = Set.of("server/discover", "subscriptions/listen");

    /**
     * Decides which generation a request belongs to, as the type describes.
     *
     * @param header      the {@code MCP-Protocol-Version} header, or {@code null} if absent
     * @param method      the JSON-RPC method, or {@code null} if the body is not a JSON-RPC message
     * @param metaVersion the version in {@code params._meta}, or {@code null} if absent or blank
     * @return the generation
     */
    @NotNull
    public static Generation of(@Nullable final String header,
                                @Nullable final String method,
                                @Nullable final String metaVersion) {
        if (method == null) {
            return MODERN;
        }
        if (metaVersion != null && !metaVersion.isBlank()) {
            return MODERN;
        }
        if ("initialize".equals(method)) {
            return LEGACY;
        }
        if (header != null && !header.isBlank()) {
            return MODERN_VERSIONS.contains(header.strip()) ? MODERN : LEGACY;
        }
        return MODERN_ONLY.contains(Objects.requireNonNull(method)) ? MODERN : LEGACY;
    }
}
