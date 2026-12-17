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

package de.splatgames.parison.server.identity.securitylog.service;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How long the security log keeps its entries, bound from {@code parison.security-log.*}.
 *
 * <p>Entries older than the retention are deleted by a daily run of {@link SecurityLogPruner}. The default of two
 * years outlives the content history on purpose: a break-in is often found late, and the log is what tells who
 * signed in when.
 *
 * @param retention how long an entry is kept; positive
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ConfigurationProperties(prefix = "parison.security-log")
public record SecurityLogProperties(@NotNull @DefaultValue("730d") Duration retention) {

    /**
     * The property that holds the retention.
     */
    public static final String RETENTION_PROPERTY = "parison.security-log.retention";

    /**
     * Validates the retention.
     *
     * @throws NullPointerException     if {@code retention} is {@code null}
     * @throws IllegalArgumentException if the retention is not positive
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SecurityLogProperties {
        Objects.requireNonNull(retention, "retention");
        if (retention.isNegative() || retention.isZero()) {
            throw new IllegalArgumentException(RETENTION_PROPERTY + " must be positive; it is " + retention);
        }
    }
}
