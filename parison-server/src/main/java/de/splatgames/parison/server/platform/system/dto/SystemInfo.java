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

package de.splatgames.parison.server.platform.system.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Describes the running server, as returned by {@code GET /api/v1/system}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name    the product name, always {@code Parison}
 * @param version the server version, for example {@code 0.1.0}, or {@code unknown} when the server runs
 *                without build information
 * @param bootId  a random id of this run of the server, new at every start
 * @param modulesHash a fingerprint of the active modules and their jars; the same for the same jars, however often
 *                    the server restarts
 * @param history     how long the server keeps the content history
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.system.web.v1.SystemController
 */
@Schema(description = "Describes the running Parison server.")
public record SystemInfo(
        @Schema(description = "The product name, always `Parison`.", example = "Parison")
        @NotNull String name,
        @Schema(description = "The server version, or `unknown` when the server runs without build information.",
                example = "0.1.0")
        @NotNull String version,
        @Schema(description = "A random id of this run of the server, new at every start and the same for every "
                + "request until the server stops. A client that sees it change knows the server restarted, so "
                + "the shell and module files it loaded may be gone or outdated: it keeps unsaved work and offers "
                + "a reload. The id is no secret, but it appears only here, never in the shell's files.",
                example = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f")
        @NotNull String bootId,
        @Schema(description = "A fingerprint (SHA-256, lower-case hexadecimal) of the active modules: their ids, "
                + "versions and jar hashes. It stays the same when the server restarts with the same modules and "
                + "changes when a module is added, removed, upgraded or rebuilt. A client compares `version` and "
                + "`modulesHash` with the values it saw at start: if both are equal the server merely restarted and "
                + "nothing needs a reload, whatever `bootId` says; if either differs, Parison or a module was "
                + "updated and the page should offer a reload.",
                example = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08")
        @NotNull String modulesHash,
        @Schema(description = "How long the server keeps the content history, as its administrator set it, so "
                + "a history can tell people how far back it reaches.")
        @NotNull History history) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SystemInfo {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(bootId, "bootId");
        Objects.requireNonNull(modulesHash, "modulesHash");
        Objects.requireNonNull(history, "history");
    }

    /**
     * How long the server keeps the content history, from the properties {@code parison.history.*}.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param retentionDays     changes whose latest edit is older than this many days are removed; the configured
     *                          retention in whole days, rounded down, so {@code 0} for a retention under one day
     * @param maxEntriesPerPath at most this many changes are kept per document and property, the newest; at least 1
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SystemHistory", description = "How long the server keeps the content history. Both bounds are "
            + "applied by a nightly run, so between two runs a property can briefly hold more or older changes.")
    public record History(
            @Schema(description = "Changes whose latest edit is older than this many days are removed: the "
                    + "configured retention in whole days, rounded down, so 0 means less than a day.", example = "365")
            long retentionDays,
            @Schema(description = "At most this many changes are kept per document and property (one history "
                    + "path), the newest.", example = "200", minimum = "1")
            int maxEntriesPerPath) {

        /**
         * Validates the components.
         *
         * @throws IllegalArgumentException if {@code retentionDays} is negative or {@code maxEntriesPerPath} is
         *                                  below 1
         */
        @SuppressWarnings("RequireJavadocComplete")
        public History {
            if (retentionDays < 0) {
                throw new IllegalArgumentException("retentionDays must not be negative: " + retentionDays);
            }
            if (maxEntriesPerPath < 1) {
                throw new IllegalArgumentException("maxEntriesPerPath must be at least 1: " + maxEntriesPerPath);
            }
        }
    }
}
