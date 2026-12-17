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

package de.splatgames.parison.cutscene.api.internal;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.function.Function;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * A codec over a JSON form written by hand.
 *
 * @param <A>    the value type
 * @param what   what the codec handles, for messages
 * @param writer writes a value, throwing {@link IllegalArgumentException} for one that has no stored form
 * @param reader reads a value, throwing {@link IllegalArgumentException} for bad JSON
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record StoredCodec<A>(@NotNull String what,
                             @NotNull Function<A, ? extends JsonNode> writer,
                             @NotNull Function<JsonNode, A> reader) implements Codec<A> {

    /**
     * Encodes a value; with Parison's JSON operations the written nodes are returned as they are, so references and
     * payloads inside them are found.
     *
     * @param <T>    the data representation
     * @param input  the value
     * @param ops    the operations
     * @param prefix ignored: the value is a whole node
     * @return the encoding, or an error naming the fault
     */
    @NotNull
    @Override
    @SuppressWarnings("unchecked")
    public <T> DataResult<T> encode(@NotNull final A input, @NotNull final DynamicOps<T> ops,
                                    @NotNull final T prefix) {
        try {
            final JsonNode node = this.writer.apply(input);
            return DataResult.success(ops == JsonNodeOps.INSTANCE ? (T) node
                    : ops.convertTo(JsonNodeOps.INSTANCE, node));
        } catch (final IllegalArgumentException failure) {
            return DataResult.error("Invalid " + this.what + ": " + failure.getMessage());
        }
    }

    /**
     * Decodes a value.
     *
     * @param <T>   the data representation
     * @param ops   the operations
     * @param input the data
     * @return the value and an empty rest, or an error naming the fault
     */
    @NotNull
    @Override
    public <T> DataResult<Pair<A, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
        try {
            return DataResult.success(Pair.of(this.reader.apply(JsonNodeOps.INSTANCE.convertTo(ops, input)),
                    ops.empty()));
        } catch (final IllegalArgumentException failure) {
            return DataResult.error("Invalid " + this.what + ": " + failure.getMessage());
        }
    }
}
