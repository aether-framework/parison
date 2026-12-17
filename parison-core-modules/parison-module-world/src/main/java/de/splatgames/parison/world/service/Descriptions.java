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

package de.splatgames.parison.world.service;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.world.api.extension.CalendarPreset;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import de.splatgames.parison.world.api.extension.SituationInput;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Describes the contributions to the world's extension points for the browser: a term as
 * {@code {"name", "title", "parameters"}}, an input and a preset as their records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Descriptions {

    /**
     * The codec of localized texts.
     */
    @NotNull
    private static final Codec<LocalizedText> TEXT = RecordCodecs.derive(LocalizedText.class);

    /**
     * The codec of situation inputs.
     */
    @NotNull
    private static final Codec<SituationInput> INPUT = RecordCodecs.derive(SituationInput.class);

    /**
     * The codec of calendar presets.
     */
    @NotNull
    private static final Codec<CalendarPreset> PRESET = RecordCodecs.derive(CalendarPreset.class);

    /**
     * Not instantiable.
     */
    private Descriptions() {
        // Utility class.
    }

    /**
     * Describes a term: its name, its title and its parameters' schema.
     *
     * @param term the term
     * @return the description
     */
    @NotNull
    public static JsonNode term(@NotNull final ConditionTerm term) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("name", term.name());
        node.set("title", encode(TEXT, term.title()));
        node.set("parameters", encode(FieldSchema.CODEC, term.parameters()));
        return node;
    }

    /**
     * Describes a situation input as its record.
     *
     * @param input the input
     * @return the description
     */
    @NotNull
    public static JsonNode input(@NotNull final SituationInput input) {
        return encode(INPUT, input);
    }

    /**
     * Describes a calendar preset as its record.
     *
     * @param preset the preset
     * @return the description
     */
    @NotNull
    public static JsonNode preset(@NotNull final CalendarPreset preset) {
        return encode(PRESET, preset);
    }

    /**
     * Encodes a value.
     *
     * @param <A>   the value's type
     * @param codec the codec
     * @param value the value
     * @return the JSON
     * @throws IllegalStateException if the codec refuses the value
     */
    @NotNull
    private static <A> JsonNode encode(@NotNull final Codec<A> codec, @NotNull final A value) {
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).result()
                .orElseThrow(() -> new IllegalStateException("Cannot describe " + value));
    }
}
