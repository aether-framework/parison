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

package de.splatgames.parison.npc.schedule.explain;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.property.Property;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ScheduleWordsNameTest {

    @Test
    @DisplayName("an object's name reads without an importer's building prefix and with its words apart")
    void buildingPrefixIsStripped() {
        assertThat(ScheduleWords.nameOf(named("bld_house_2", List.of()))).isEqualTo("House 2");
        assertThat(ScheduleWords.nameOf(named("BLDG-townHall", List.of()))).isEqualTo("Town Hall");
        assertThat(ScheduleWords.nameOf(named("bakery", List.of()))).isEqualTo("Bakery");
        assertThat(ScheduleWords.nameOf(named("bld_", List.of()))).isEqualTo("Bld");
        assertThat(ScheduleWords.nameOf(named("  ", List.of()))).isEmpty();
    }

    @Test
    @DisplayName("a display property wins over the stored name")
    void displayPropertyWins() {
        assertThat(ScheduleWords.nameOf(named("bld_house_2", List.of(Property.string("displayName", "Mira's house")))))
                .isEqualTo("Mira's house");
        assertThat(ScheduleWords.nameOf(named("bld_house_2", List.of(Property.string("title", " ")))))
                .isEqualTo("House 2");
    }

    /**
     * Returns a rectangle object with a name and properties.
     *
     * @param name       the stored name
     * @param properties the properties
     * @return the object
     */
    @NotNull
    private static MapObject named(@NotNull final String name, @NotNull final List<Property> properties) {
        return new MapObject(0.0, 0.0, 1, "a0", name, "", ObjectShape.RECTANGLE, 16.0, 16.0, 0.0, 0L, true, 1.0,
                Optional.empty(), List.of(), Optional.empty(), properties, Optional.empty());
    }
}
