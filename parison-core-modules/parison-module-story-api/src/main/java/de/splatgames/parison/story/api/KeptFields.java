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

package de.splatgames.parison.story.api;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.story.api.internal.KeptCodec;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The stored fields of a story record this version does not know, kept so that a read and a write lose nothing.
 *
 * <p>A document written by a newer version or by another tool may hold more fields. Every record of the Story API
 * carries them in a {@code kept} component, and its codec writes them back beside the known ones. Code that changes a
 * record passes the component on; code that makes a new record uses {@link #NONE}.
 *
 * <p>A reference inside a record, such as a character of a point, may have unknown fields too. Then the stored
 * reference is kept here under the name of its component. Its unknown fields are written back as long as the record
 * still holds that reference, and dropped once it holds another one.
 *
 * <p>Instances are immutable and thread-safe: the constructor and {@link #fields()} copy the values.
 *
 * @param fields the fields by name, in stored order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record KeptFields(@NotNull @Unmodifiable Map<String, JsonNode> fields) {

    /**
     * No fields.
     */
    @NotNull
    public static final KeptFields NONE = new KeptFields(Map.of());

    /**
     * Reads and writes the fields as one object. The codecs of the Story API's records spread that object over the
     * record's own.
     */
    @NotNull
    public static final Codec<KeptFields> CODEC = new KeptCodec();

    /**
     * Copies the fields.
     *
     * @throws NullPointerException if {@code fields}, a name or a value is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeptFields {
        fields = copy(Objects.requireNonNull(fields, "fields"));
    }

    /**
     * Returns copies of the fields, so changing a returned value changes nothing here.
     *
     * @return the fields by name, in stored order
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public @Unmodifiable Map<String, JsonNode> fields() {
        return copy(this.fields);
    }

    /**
     * Copies fields with their values.
     *
     * @param fields the fields
     * @return an unmodifiable copy in the same order
     * @throws NullPointerException if a name or a value is {@code null}
     */
    @NotNull
    private static @Unmodifiable Map<String, JsonNode> copy(@NotNull final Map<String, JsonNode> fields) {
        if (fields.isEmpty()) {
            return Map.of();
        }
        final Map<String, JsonNode> copy = new LinkedHashMap<>();
        fields.forEach((name, value) -> copy.put(Objects.requireNonNull(name, "name"), value.deepCopy()));
        return Collections.unmodifiableMap(copy);
    }
}
