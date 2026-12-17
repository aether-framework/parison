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

package de.splatgames.parison.world.term;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Reads the parameters of the built-in terms; a missing or malformed parameter reads as empty.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TermParams {

    /**
     * Not instantiable.
     */
    private TermParams() {
        // Utility class.
    }

    /**
     * Reads a whole number that fits an {@code int}.
     *
     * @param params the parameters
     * @param name   the parameter's name
     * @return the number, or empty
     */
    @NotNull
    static OptionalInt integer(@NotNull final Map<String, JsonNode> params, @NotNull final String name) {
        final JsonNode node = params.get(name);
        if (node == null || !node.isIntegralNumber() || !node.canConvertToInt()) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(node.intValue());
    }

    /**
     * Reads a text.
     *
     * @param params the parameters
     * @param name   the parameter's name
     * @return the text, or empty
     */
    @NotNull
    static Optional<String> text(@NotNull final Map<String, JsonNode> params, @NotNull final String name) {
        final JsonNode node = params.get(name);
        return node != null && node.isString() ? Optional.of(node.stringValue()) : Optional.empty();
    }

    /**
     * Reads a non-empty array of texts.
     *
     * @param params the parameters
     * @param name   the parameter's name
     * @return the texts in order, or empty if the parameter is missing, empty or holds anything but texts
     */
    @NotNull
    static Optional<@Unmodifiable List<String>> keys(@NotNull final Map<String, JsonNode> params,
                                                       @NotNull final String name) {
        final JsonNode node = params.get(name);
        if (node == null || !node.isArray() || node.isEmpty()) {
            return Optional.empty();
        }
        final List<String> keys = new ArrayList<>();
        for (final JsonNode element : node) {
            if (!element.isString()) {
                return Optional.empty();
            }
            keys.add(element.stringValue());
        }
        return Optional.of(List.copyOf(keys));
    }

    /**
     * Decodes a parameter with a codec.
     *
     * @param <A>    the value's type
     * @param codec  the codec
     * @param params the parameters
     * @param name   the parameter's name
     * @return the value, or empty if the parameter is missing or does not decode
     */
    @NotNull
    static <A> Optional<A> decode(@NotNull final Codec<A> codec, @NotNull final Map<String, JsonNode> params,
                                  @NotNull final String name) {
        final JsonNode node = params.get(name);
        if (node == null) {
            return Optional.empty();
        }
        try {
            final DataResult<A> result = codec.parse(JsonNodeOps.INSTANCE, node);
            return result.result();
        } catch (final IllegalArgumentException | NullPointerException broken) {
            return Optional.empty();
        }
    }
}
