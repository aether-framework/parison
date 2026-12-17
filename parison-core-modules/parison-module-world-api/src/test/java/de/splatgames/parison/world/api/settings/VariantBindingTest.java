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

package de.splatgames.parison.world.api.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.world.api.calendar.Calendar;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class VariantBindingTest {

    @Test
    @DisplayName("a binding names an input or flag only for those sources, and a dimension once per world")
    void validates() {
        final VariantBinding season = new VariantBinding("season", VariantSource.PERIOD, Optional.empty());
        final VariantBinding weather = new VariantBinding("weather", VariantSource.INPUT,
                Optional.of("acme.weather/weather"));

        assertThat(new WorldSettings(Calendar.PLAIN, List.of(), List.of(), List.of(season, weather)).bindings())
                .containsExactly(season, weather);
        assertThat(new WorldSettings(Calendar.PLAIN, List.of(), List.of()).bindings()).isEmpty();
        assertThatThrownBy(() -> new VariantBinding("season", VariantSource.PERIOD, Optional.of("x")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VariantBinding("weather", VariantSource.INPUT, Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VariantBinding("weather", VariantSource.INPUT, Optional.of("weather")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VariantBinding("festival", VariantSource.FLAG, Optional.of("not an id")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VariantBinding(" ", VariantSource.WEEKDAY, Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorldSettings(Calendar.PLAIN, List.of(), List.of(), List.of(season,
                new VariantBinding("season", VariantSource.WEEKDAY, Optional.empty()))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
