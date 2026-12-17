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
package de.splatgames.parison.dialog.play;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Something in the form it is stored in, as a browser sends it along before it is stored.
 *
 * @param json the JSON
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Sent(@NotNull ObjectNode json) {

    /**
     * Takes the JSON as it is.
     */
    @NotNull
    public static final Codec<Sent> CODEC = new SentCodec();

    /**
     * The JSON schema: any object. What it is made of is checked when it is read.
     */
    @NotNull
    public static final JsonNode SCHEMA = JsonNodeFactory.instance.objectNode().put("type", "object");

    /**
     * Checks the component.
     *
     * @throws NullPointerException if {@code json} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Sent {
        Objects.requireNonNull(json, "json");
    }

    /**
     * Writes and reads what was sent without looking into it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SentCodec implements Codec<Sent> {

        /**
         * Creates the codec.
         */
        private SentCodec() {
        }

        /**
         * Writes the JSON.
         *
         * @param <T>    the data representation
         * @param input  what was sent
         * @param ops    the operations
         * @param prefix ignored, because the JSON is a whole value
         * @return the JSON
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Sent input, @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            return DataResult.success(ops.convertTo(JsonNodeOps.INSTANCE, input.json()));
        }

        /**
         * Reads the JSON.
         *
         * @param <T>   the data representation
         * @param ops   the operations
         * @param input the data
         * @return what was sent, or an error when it is no object
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Sent, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            return JsonNodeOps.INSTANCE.convertTo(ops, input) instanceof final ObjectNode json
                    ? DataResult.success(Pair.of(new Sent(json), ops.empty()))
                    : DataResult.error("Only a JSON object can be sent here");
        }
    }
}
