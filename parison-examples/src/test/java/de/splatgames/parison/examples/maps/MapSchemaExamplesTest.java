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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.map.api.schema.SchemaProblem;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of {@link MapSchemaExamples}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MapSchemaExamplesTest {

    @Test
    @DisplayName("the spot schema has its three fields and a default facing")
    void spotSchema() {
        final PropertySchema spot = MapSchemaExamples.spotSchema();

        assertThat(spot.fields()).hasSize(3);
        assertThat(spot.defaults()).extracting(Property::value).containsExactly("down");
        assertThat(spot.field("face").orElseThrow().label().orElseThrow().in("de")).isEqualTo("Blickrichtung");
        assertThat(spot.check(List.of(Property.of("radius", "float", "2048")))).extracting(SchemaProblem::code)
                .containsExactly("max");
    }

    @Test
    @DisplayName("the weather schema reports a rain range that breaks its grammar")
    void weatherSchema() {
        final PropertySchema schema = MapSchemaExamples.weatherSchema();

        assertThat(schema.check(List.of(Property.string("rain", "2-5")))).isEmpty();
        assertThat(schema.check(List.of(Property.string("rain", "lots")))).extracting(problem -> problem.message()
                .text()).containsExactly("Write a range such as 2-5");
    }
}
