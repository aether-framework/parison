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

package de.splatgames.parison.examples.shops;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.effect.WorldMoment;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of the example that gives the player something the world itself does not know.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PocketTest {

    @Test
    @DisplayName("after two loaves were given the player has bread, and nobody knows about the cake")
    void givesAndAsks() {
        final WorldMoment before = WorldMoment.of(new GameTime(0, 600), new Situation(600, "monday",
                Optional.empty(), 1, Map.of(), Map.of(), Map.of()));
        final WorldMoment after = before.apply(Pocket.give("bread", 2));

        assertThat(Pocket.has(before, "bread")).isEqualTo(Truth.UNKNOWN);
        assertThat(Pocket.has(after, "bread")).isEqualTo(Truth.TRUE);
        assertThat(Pocket.has(after, "cake")).isEqualTo(Truth.UNKNOWN);
    }
}
