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

package de.splatgames.parison.story.api.internal;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.story.api.KeptFields;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads and writes kept fields as one object, value by value as they are stored.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class KeptCodec implements Codec<KeptFields> {

    /**
     * Creates the codec.
     */
    public KeptCodec() {
        // No state.
    }

    /**
     * Encodes the fields as an object.
     *
     * @param <T>    the representation
     * @param input  the fields
     * @param ops    the operations of the representation
     * @param prefix ignored: the fields are a whole value
     * @return the encoding
     */
    @NotNull
    @Override
    public <T> DataResult<T> encode(@NotNull final KeptFields input, @NotNull final DynamicOps<T> ops,
                                    @NotNull final T prefix) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        input.fields().forEach(node::set);
        return DataResult.success(ops.convertTo(JsonNodeOps.INSTANCE, node));
    }

    /**
     * Decodes the fields of an object.
     *
     * @param <T>   the representation
     * @param ops   the operations of the representation
     * @param input the data
     * @return the fields and an empty rest, or an error if the data is no object
     */
    @NotNull
    @Override
    public <T> DataResult<Pair<KeptFields, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
        final JsonNode stored = JsonNodeOps.INSTANCE.convertTo(ops, input);
        if (!stored.isObject()) {
            return DataResult.error("Kept fields are an object, not " + stored.getNodeType());
        }
        final Map<String, JsonNode> fields = new LinkedHashMap<>();
        stored.properties().forEach(field -> fields.put(field.getKey(), field.getValue()));
        return DataResult.success(Pair.of(new KeptFields(fields), ops.empty()));
    }
}
