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

package de.splatgames.parison.server.content.blob.service;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How long unused content stays before it is collected, bound from {@code parison.blobs.*}.
 *
 * <p>The grace period protects content that is being saved: an upload writes the content before the owner that uses
 * it, so content is only collected once nobody used it and it was not stored again for the whole period. One day by
 * default, far longer than any upload takes.
 *
 * @param grace how long unused content stays; at least {@link #MIN_GRACE}, so content an upload has stored but not
 *              yet put to use is never collected
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BlobCollector
 */
@ConfigurationProperties(prefix = "parison.blobs")
public record BlobProperties(@NotNull @DefaultValue("1d") Duration grace) {

    /**
     * The property that holds the grace period.
     */
    public static final String GRACE_PROPERTY = "parison.blobs.grace";

    /**
     * The shortest grace period: one hour.
     */
    @NotNull
    public static final Duration MIN_GRACE = Duration.ofHours(1);

    /**
     * Validates the grace period.
     *
     * @throws NullPointerException     if {@code grace} is {@code null}
     * @throws IllegalArgumentException if the grace period is shorter than {@link #MIN_GRACE}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BlobProperties {
        Objects.requireNonNull(grace, "grace");
        if (grace.compareTo(MIN_GRACE) < 0) {
            throw new IllegalArgumentException(GRACE_PROPERTY + " must be at least " + MIN_GRACE + "; it is " + grace);
        }
    }
}
