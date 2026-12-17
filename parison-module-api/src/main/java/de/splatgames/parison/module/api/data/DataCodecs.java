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

package de.splatgames.parison.module.api.data;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Provides the codecs module data needs beyond the ones Aether Datafixers ships in
 * {@link Codecs}.
 *
 * <p>{@link RecordCodecs} uses these codecs for map and enum components; a module that writes its codecs by hand uses
 * them the same way.
 *
 * <p>The class is stateless; every returned codec is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RecordCodecs
 */
public final class DataCodecs {

    /**
     * Prevents instantiation; the class only offers static factories.
     */
    private DataCodecs() {
    }

    /**
     * Returns a codec for maps with string keys, encoded as a map whose keys are the map's keys.
     *
     * <p>Encoding keeps the iteration order of the map, so an ordered map produces the same output on every run; a
     * {@link java.util.HashMap} does not. Decoding keeps the order of the input and returns an unmodifiable map in that
     * order. Keys of the input must be strings; a duplicate key keeps its last value. Encoding fails for a
     * {@code null} key or value, decoding fails for a non-string key or a value the value codec rejects, and the error
     * names the key.
     *
     * @param <V>        the value type
     * @param valueCodec the codec of the values
     * @return the map codec
     * @throws NullPointerException if {@code valueCodec} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static <V> Codec<Map<String, V>> stringMap(@NotNull final Codec<V> valueCodec) {
        Objects.requireNonNull(valueCodec, "valueCodec");
        return new StringMapCodec<>(valueCodec);
    }

    /**
     * Returns a codec for the constants of an enum, encoded as their {@link Enum#name() name}.
     *
     * <p>Decoding is exact and case-sensitive; an unknown name fails with an error that lists the valid names. Renaming
     * a constant therefore needs a data fix that renames the stored value.
     *
     * @param <E>  the enum type
     * @param type the enum class
     * @return the enum codec
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static <E extends Enum<E>> Codec<E> enumByName(@NotNull final Class<E> type) {
        Objects.requireNonNull(type, "type");
        final String validNames = Arrays.stream(type.getEnumConstants())
                .map(Enum::name)
                .collect(Collectors.joining(", "));
        return Codecs.STRING.flatXmap(
                name -> {
                    for (final E constant : type.getEnumConstants()) {
                        if (constant.name().equals(name)) {
                            return DataResult.success(constant);
                        }
                    }
                    return DataResult.error("Unknown " + type.getSimpleName() + " \"" + name + "\"; expected one of "
                            + validNames);
                },
                constant -> DataResult.success(constant.name()));
    }

    /**
     * Encodes and decodes maps with string keys; see {@link DataCodecs#stringMap(Codec)}.
     *
     * @param <V>        the value type
     * @param valueCodec the codec of the values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record StringMapCodec<V>(@NotNull Codec<V> valueCodec) implements Codec<Map<String, V>> {

        /**
         * Encodes the entries in iteration order into a new map.
         *
         * <p>Like the list codec of Aether Datafixers, the codec ignores the prefix: a map is a complete value, never
         * a part merged into another one.
         *
         * @param <T>    the data representation
         * @param input  the map to encode
         * @param ops    the operations of the data representation
         * @param prefix ignored
         * @return the encoded map, or the first error with the offending key
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final Map<String, V> input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            T result = ops.emptyMap();
            for (final Map.Entry<String, V> entry : input.entrySet()) {
                final String key = entry.getKey();
                final V value = entry.getValue();
                if (key == null) {
                    return DataResult.error("Map key is null");
                }
                if (value == null) {
                    return DataResult.error("Value of map key \"" + key + "\" is null");
                }
                final DataResult<T> encoded = this.valueCodec.encodeStart(ops, value);
                if (encoded.isError()) {
                    return DataResult.error("Map key \"" + key + "\": " + encoded.error().orElse(""));
                }
                final DataResult<T> merged = ops.mergeToMap(result, ops.createString(key), encoded.result()
                        .orElseThrow());
                if (merged.isError()) {
                    return merged;
                }
                result = merged.result().orElseThrow();
            }
            return DataResult.success(result);
        }

        /**
         * Decodes every entry of a map in input order.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the encoded map
         * @return the decoded unmodifiable map paired with the representation's empty value, or the first error with
         *         the offending key
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<Map<String, V>, T>> decode(@NotNull final DynamicOps<T> ops,
                                                             @NotNull final T input) {
            final DataResult<Stream<Pair<T, T>>> entries = ops.getMapEntries(input);
            if (entries.isError()) {
                return DataResult.error(entries.error().orElse("Not a map"));
            }
            final Map<String, V> result = new LinkedHashMap<>();
            final Iterator<Pair<T, T>> iterator = entries.result().orElseThrow().iterator();
            while (iterator.hasNext()) {
                final Pair<T, T> entry = iterator.next();
                final T keyValue = entry.first();
                final T value = entry.second();
                final DataResult<String> key = keyValue == null
                        ? DataResult.error("Map key is null")
                        : ops.getStringValue(keyValue);
                if (key.isError()) {
                    return DataResult.error("Map key is not a string: " + key.error().orElse(""));
                }
                final String name = key.result().orElseThrow();
                final DataResult<V> decoded = value == null
                        ? DataResult.error("value is null")
                        : this.valueCodec.parse(ops, value);
                if (decoded.isError()) {
                    return DataResult.error("Map key \"" + name + "\": " + decoded.error().orElse(""));
                }
                result.put(name, decoded.result().orElseThrow());
            }
            return DataResult.success(Pair.of(Collections.unmodifiableMap(result), ops.empty()));
        }
    }
}
