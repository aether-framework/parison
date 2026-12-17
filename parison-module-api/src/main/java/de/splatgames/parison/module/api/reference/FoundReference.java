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

package de.splatgames.parison.module.api.reference;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One reference that
 * {@link References#find(de.splatgames.aether.datafixers.api.codec.Codec, tools.jackson.databind.JsonNode)} found in
 * a document's content.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kind     the id of the reference's {@link ReferenceKind}, such as {@code asset}
 * @param target   the id of the thing it points at, such as a file's id as text
 * @param revision the revision a file reference pins, or {@code null} for one that follows the current revision and
 *                 for every other kind
 * @param path     where the reference sits in the content, as a JSON Pointer (RFC 6901): {@code /image} or
 *                 {@code /sprites/2/image}; the empty text for a reference that is the whole content
 * @author Erik Pförtner
 * @since 0.1.0
 * @see References
 */
public record FoundReference(@NotNull String kind, @NotNull String target, @Nullable Integer revision,
                             @NotNull String path) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code kind}, {@code target} or {@code path} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FoundReference {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(path, "path");
    }
}
