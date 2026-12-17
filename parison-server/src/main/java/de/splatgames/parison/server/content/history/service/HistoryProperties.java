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

package de.splatgames.parison.server.content.history.service;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How long the content history keeps its rows, from the properties {@code parison.history.*}.
 *
 * <p>Both bounds are applied by {@link HistoryPruner} when it runs, nightly by default; between runs a busy property
 * can briefly hold more rows.
 *
 * @param retention  {@code parison.history.retention}: rows whose latest change is older than this are removed; 365
 *                   days if not set
 * @param maxPerPath {@code parison.history.max-per-path}: at most this many rows are kept per document and path, the
 *                   newest; 200 if not set
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HistoryPruner
 */
@ConfigurationProperties(prefix = "parison.history")
public record HistoryProperties(@NotNull @DefaultValue("365d") Duration retention,
                                @DefaultValue("200") int maxPerPath) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code retention} is {@code null}
     * @throws IllegalArgumentException if the retention is not positive or the maximum is below 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public HistoryProperties {
        Objects.requireNonNull(retention, "retention");
        if (retention.isNegative() || retention.isZero()) {
            throw new IllegalArgumentException("parison.history.retention must be positive; it is " + retention);
        }
        if (maxPerPath < 1) {
            throw new IllegalArgumentException("parison.history.max-per-path must be at least 1; it is "
                    + maxPerPath);
        }
    }
}
