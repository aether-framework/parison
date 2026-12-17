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

package de.splatgames.parison.cutscene.api.step;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.cutscene.api.internal.StoredCodec;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Stores the components of a record under the names form fields have: {@code durationMs} becomes {@code duration_ms}.
 *
 * <p>A form stores what people enter under the ids of its fields, which are lower-case words joined by underscores, and
 * a Java component is written in camel case. Records inside the record are stored the same way; a type that brings its
 * own codec is not touched.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StoredNames {

    /**
     * Where a new word begins.
     */
    @NotNull
    private static final Pattern WORD = Pattern.compile("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])");

    /**
     * Not instantiable.
     */
    private StoredNames() {
    }

    /**
     * Returns the stored name of a component.
     *
     * @param component the name in Java
     * @return the name in lower case, with an underscore where a new word begins
     */
    @NotNull
    static String of(@NotNull final String component) {
        return WORD.matcher(component).replaceAll("_").toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the codec of a record whose components are stored under these names.
     *
     * @param <R>    the record
     * @param record the record
     * @return the codec
     * @throws IllegalArgumentException if the record cannot be stored, or two components get one name
     */
    @NotNull
    static <R extends Record> Codec<R> codec(@NotNull final Class<R> record) {
        final Codec<R> plain = RecordCodecs.derive(record);
        check(record, new HashSet<>());
        return new StoredCodec<>(record.getSimpleName(),
                value -> object(record, value(plain.encodeStart(JsonNodeOps.INSTANCE, value)), true),
                node -> value(plain.parse(JsonNodeOps.INSTANCE, object(record, node, false))));
    }

    /**
     * Returns the value of a result.
     *
     * @param <T>    the value type
     * @param result the result
     * @return the value
     * @throws IllegalArgumentException if the result is an error
     */
    @NotNull
    private static <T> T value(@NotNull final DataResult<T> result) {
        return result.getOrThrow(IllegalArgumentException::new);
    }

    /**
     * Checks that no two components of a record, or of a record inside it, get one name.
     *
     * @param type    a type
     * @param checked the records already looked at
     * @throws IllegalArgumentException if two do
     */
    private static void check(@NotNull final Type type, @NotNull final Set<Class<?>> checked) {
        if (type instanceof final ParameterizedType generic) {
            for (final Type argument : generic.getActualTypeArguments()) {
                check(argument, checked);
            }
        }
        if (!(type instanceof final Class<?> record) || !isStoredByComponents(record) || !checked.add(record)) {
            return;
        }
        final Map<String, String> names = new LinkedHashMap<>();
        for (final RecordComponent component : record.getRecordComponents()) {
            final String other = names.put(of(component.getName()), component.getName());
            if (other != null) {
                throw new IllegalArgumentException("\"" + other + "\" and \"" + component.getName()
                        + "\" of the record " + record.getSimpleName() + " are both stored as \""
                        + of(component.getName()) + "\". Rename one of them.");
            }
            check(component.getGenericType(), checked);
        }
    }

    /**
     * Tells whether a type inside a record is stored by its components.
     *
     * @param type the type
     * @return {@code false} if it is no record or brings its own codec
     */
    private static boolean isStoredByComponents(@NotNull final Class<?> type) {
        return type.isRecord() && !bringsCodec(type);
    }

    /**
     * Tells whether a type brings its own codec.
     *
     * @param type the type
     * @return {@code true} if it has a constant {@link RecordCodecs#CODEC_FIELD}
     */
    static boolean bringsCodec(@NotNull final Class<?> type) {
        try {
            return Codec.class.isAssignableFrom(type.getField(RecordCodecs.CODEC_FIELD).getType());
        } catch (final NoSuchFieldException none) {
            return false;
        }
    }

    /**
     * Renames what a value holds.
     *
     * @param type    the Java type of the value
     * @param value   the value
     * @param storing {@code true} from the names in Java to the stored ones, {@code false} for the way back
     * @return the renamed copy, or the value itself if nothing in it has a name
     */
    @NotNull
    private static JsonNode rename(@NotNull final Type type, @NotNull final JsonNode value, final boolean storing) {
        if (type instanceof final Class<?> record && isStoredByComponents(record)) {
            return object(record, value, storing);
        }
        if (!(type instanceof final ParameterizedType generic)) {
            return value;
        }
        final Type inner = generic.getActualTypeArguments()[generic.getActualTypeArguments().length - 1];
        if (generic.getRawType() == Optional.class) {
            return rename(inner, value, storing);
        }
        if (generic.getRawType() == List.class && value.isArray()) {
            final ArrayNode renamed = JsonNodeFactory.instance.arrayNode();
            value.forEach(element -> renamed.add(rename(inner, element, storing)));
            return renamed;
        }
        if (generic.getRawType() == Map.class && value.isObject()) {
            final ObjectNode renamed = JsonNodeFactory.instance.objectNode();
            value.forEachEntry((key, element) -> renamed.set(key, rename(inner, element, storing)));
            return renamed;
        }
        return value;
    }

    /**
     * Renames the fields of a record.
     *
     * @param record  the record
     * @param value   its data
     * @param storing {@code true} from the names in Java to the stored ones, {@code false} for the way back
     * @return the renamed copy without fields the record does not know, or the value itself if it is no object
     */
    @NotNull
    private static JsonNode object(@NotNull final Class<?> record, @NotNull final JsonNode value,
                                   final boolean storing) {
        if (!value.isObject()) {
            return value;
        }
        final ObjectNode renamed = JsonNodeFactory.instance.objectNode();
        for (final RecordComponent component : record.getRecordComponents()) {
            final String java = component.getName();
            final JsonNode held = value.get(storing ? java : of(java));
            if (held != null) {
                renamed.set(storing ? of(java) : java, rename(component.getGenericType(), held, storing));
            }
        }
        return renamed;
    }
}
