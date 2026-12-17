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

package de.splatgames.parison.examples.maps;

import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.map.api.schema.Unit;
import de.splatgames.parison.map.api.schema.ValueCodec;
import de.splatgames.parison.module.api.LocalizedText;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for the Map module's property schemas: {@link PropertySchema} and {@link ValueCodec}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapSchemaExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private MapSchemaExamples() {
    }

    /**
     * Builds the schema of a spot where a character stands.
     *
     * @return the schema
     */
    @NotNull
    public static PropertySchema spotSchema() {
        // @start region="propertySchema"
        final PropertySchema spot = PropertySchema.builder()
                .enumeration("face", "down", "up", "left", "right").defaultValue("down")
                .label(LocalizedText.of("Facing", Map.of("de", "Blickrichtung", "ja", "向き")))
                .number("radius").unit(Unit.PIXELS).range(0, 1024)
                .location("home").kinds("acme.npc:npc-spot")
                .build();
        // @end
        return spot;
    }

    /**
     * Builds a schema with a field whose text follows a grammar.
     *
     * @return the schema
     */
    @NotNull
    public static PropertySchema weatherSchema() {
        // @start region="valueCodec"
        final ValueCodec range = ValueCodec.of("acme.weather:range", text ->
                text.matches("\\d+-\\d+") ? Optional.empty()
                        : Optional.of(LocalizedText.of("Write a range such as 2-5")));
        final PropertySchema schema = PropertySchema.builder()
                .text("rain").codec(range)
                .build();
        // @end
        return schema;
    }
}
