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

package de.splatgames.parison.server.content.live.service;

import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * What became of one operation an in-process participant sent: the {@code ack} or {@code nack} a browser would have
 * received, as a value.
 *
 * @param applied whether the operation was applied
 * @param reason  the reason of a refusal, one of the live channel's {@code nack} reasons such as {@code conflict} or
 *                {@code read-only}; {@code null} when applied
 * @param echo    what the server answers the sender alone, such as what painted cells held before; {@code null} if
 *                there is none
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiveHub#submit
 */
public record LiveAnswer(boolean applied, @Nullable String reason, @Nullable JsonNode echo) {

    /**
     * Checks that a refusal and only a refusal has a reason.
     *
     * @throws IllegalArgumentException if a refused answer has no reason, or an applied one has one
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LiveAnswer {
        if (applied == (reason != null)) {
            throw new IllegalArgumentException("A refused operation has a reason, an applied one none");
        }
    }
}
