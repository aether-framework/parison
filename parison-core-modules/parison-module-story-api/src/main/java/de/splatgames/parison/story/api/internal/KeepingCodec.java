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
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.story.api.KeptFields;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The codec of a record that keeps the stored fields it does not know.
 *
 * <p>The record has a {@link KeptFields} component named {@value #KEPT}. The codec is the derived one of
 * {@link RecordCodecs}, except that this component is not a field of the stored form: it is filled with the fields no
 * other component is named after, and they are written back beside the known ones.
 *
 * <p>A component of another module, such as a reference to a character, may drop fields it does not know. What is
 * stored for it is then kept whole under the component's name. The dropped fields are written back inside the component
 * as long as its value is the one that was read; another value, such as another character, leaves them behind.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param <A>     the record type
 * @param what    the record's name, for messages
 * @param known   the names of the stored fields the record knows
 * @param nested  the names among them whose value may be an object of another module
 * @param derived the derived codec, in whose form the kept fields are nested
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record KeepingCodec<A extends Record>(@NotNull String what,
                                             @NotNull Set<String> known,
                                             @NotNull Set<String> nested,
                                             @NotNull Codec<A> derived) implements Codec<A> {

    /**
     * The name of the component that holds the kept fields.
     */
    public static final String KEPT = "kept";

    /**
     * Derives the codec of a record.
     *
     * @param <A>  the record type
     * @param type the record, public, with a {@link KeptFields} component named {@value #KEPT}
     * @return the codec
     * @throws NullPointerException     if {@code type} is {@code null}
     * @throws IllegalArgumentException if the record has no such component or no codec can be derived for it
     */
    @NotNull
    public static <A extends Record> KeepingCodec<A> derive(@NotNull final Class<A> type) {
        final Map<String, Class<?>> components = Arrays.stream(type.getRecordComponents())
                .collect(Collectors.toMap(RecordComponent::getName, RecordComponent::getType));
        if (components.remove(KEPT) != KeptFields.class) {
            throw new IllegalArgumentException(type.getName() + " has no component " + KEPT + " of kept fields");
        }
        final Set<String> known = Set.copyOf(components.keySet());
        components.values().removeIf(component -> !component.isRecord() && component != Optional.class);
        return new KeepingCodec<>(type.getSimpleName(), known, Set.copyOf(components.keySet()),
                RecordCodecs.derive(type));
    }

    /**
     * Encodes a record with its kept fields beside the known ones.
     *
     * @param <T>    the representation
     * @param input  the record
     * @param ops    the operations of the representation
     * @param prefix ignored: the record is a whole value
     * @return the encoding, or an error if a kept field has the name of a known one
     */
    @NotNull
    @Override
    @SuppressWarnings("unchecked")
    public <T> DataResult<T> encode(@NotNull final A input, @NotNull final DynamicOps<T> ops,
                                    @NotNull final T prefix) {
        return this.derived.encodeStart(JsonNodeOps.INSTANCE, input).flatMap(encoded -> {
            final ObjectNode node = (ObjectNode) encoded;
            final JsonNode kept = node.remove(KEPT);
            for (final Map.Entry<String, JsonNode> field : kept.properties()) {
                final JsonNode written = node.get(field.getKey());
                if (this.nested.contains(field.getKey()) && field.getValue().isObject()) {
                    if (written != null && holds(field.getValue(), written)) {
                        fill((ObjectNode) written, field.getValue());
                    }
                    continue;
                }
                if (this.known.contains(field.getKey())) {
                    return DataResult.error("Invalid " + this.what + ": the field " + field.getKey()
                            + " is known and cannot be a kept one");
                }
                node.set(field.getKey(), field.getValue());
            }
            // The node itself is handed on, because the marks of references hang on the nodes inside it.
            return DataResult.success(ops == JsonNodeOps.INSTANCE ? (T) node
                    : ops.convertTo(JsonNodeOps.INSTANCE, node));
        });
    }

    /**
     * Decodes a record and keeps the fields it does not know.
     *
     * @param <T>   the representation
     * @param ops   the operations of the representation
     * @param input the data
     * @return the record and an empty rest, or an error naming the fault
     */
    @NotNull
    @Override
    public <T> DataResult<Pair<A, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
        final JsonNode stored = JsonNodeOps.INSTANCE.convertTo(ops, input);
        if (!stored.isObject()) {
            return DataResult.error("Invalid " + this.what + ": an object is expected, not " + stored.getNodeType());
        }
        final ObjectNode record = ((ObjectNode) stored).objectNode();
        final ObjectNode fields = record.objectNode();
        stored.properties().forEach(field -> (this.known.contains(field.getKey()) ? record : fields)
                .set(field.getKey(), field.getValue()));
        record.set(KEPT, fields);
        return this.derived.parse(JsonNodeOps.INSTANCE, record).flatMap(value -> {
            if (this.nested.stream().noneMatch(name -> stored.path(name).isObject())) {
                return DataResult.success(Pair.of(value, ops.empty()));
            }
            return this.derived.encodeStart(JsonNodeOps.INSTANCE, value).flatMap(written -> {
                for (final String name : this.nested) {
                    final JsonNode before = stored.path(name);
                    if (before.isObject() && !holds(written.path(name), before)) {
                        fields.set(name, before);
                    }
                }
                return this.derived.parse(JsonNodeOps.INSTANCE, record);
            }).map(whole -> Pair.of(whole, ops.empty()));
        });
    }

    /**
     * Tells whether a value has everything another one has.
     *
     * @param value the value
     * @param part  the other one
     * @return whether every field of {@code part} is in {@code value} with the same content
     */
    private static boolean holds(@NotNull final JsonNode value, @NotNull final JsonNode part) {
        if (!value.isObject() || !part.isObject()) {
            return value.equals(part);
        }
        return part.properties().stream()
                .allMatch(field -> value.has(field.getKey()) && holds(value.get(field.getKey()), field.getValue()));
    }

    /**
     * Adds the fields a value lacks, in place, because the marks of references hang on the nodes inside it.
     *
     * @param value  the value, changed by this
     * @param stored what was stored for it, with everything it has
     */
    private static void fill(@NotNull final ObjectNode value, @NotNull final JsonNode stored) {
        stored.properties().forEach(field -> {
            final JsonNode written = value.get(field.getKey());
            if (written == null) {
                value.set(field.getKey(), field.getValue());
            } else if (written.isObject()) {
                fill((ObjectNode) written, field.getValue());
            }
        });
    }
}
