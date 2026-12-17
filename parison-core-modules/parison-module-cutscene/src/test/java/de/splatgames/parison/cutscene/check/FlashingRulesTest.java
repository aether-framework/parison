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

package de.splatgames.parison.cutscene.check;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What counts as one change of a flash: luminance as the accessibility guidelines define it, a tenth of it with the
 * darker side below 0.8, or a saturated red.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FlashingRulesTest {

    /**
     * Black is 0, white is 1, and the grays near the limits lie where the guidelines put them.
     */
    @Test
    @DisplayName("relative luminance")
    void luminance() {
        assertThat(Flashing.luminance("#000000")).hasValue(0);
        assertThat(Flashing.luminance("#fff").getAsDouble()).isCloseTo(1, within(1e-9));
        assertThat(Flashing.luminance("#595959").getAsDouble()).isLessThan(0.1);
        assertThat(Flashing.luminance("#5a5a5a").getAsDouble()).isGreaterThan(0.1);
        assertThat(Flashing.luminance("#e7e7e7").getAsDouble()).isLessThan(0.8);
        assertThat(Flashing.luminance("#e8e8e8").getAsDouble()).isGreaterThan(0.8);
        assertThat(Flashing.luminance("red")).isEmpty();
        assertThat(Flashing.luminance("#12345")).isEmpty();
    }

    /**
     * A change of brightness counts from a tenth with the darker side below 0.8, and always when a side is unknown.
     */
    @Test
    @DisplayName("a change of brightness")
    void general() {
        assertThat(Flashing.isGeneral(List.of("#000000", "#595959"))).isFalse();
        assertThat(Flashing.isGeneral(List.of("#000000", "#5a5a5a"))).isTrue();
        assertThat(Flashing.isGeneral(List.of("#ffffff", "#e8e8e8"))).isFalse();
        assertThat(Flashing.isGeneral(List.of("#ffffff", "#e7e7e7"))).isTrue();
        assertThat(Flashing.isGeneral(List.of("#ffffff"))).isTrue();
        assertThat(Flashing.isGeneral(List.of())).isTrue();
        assertThat(Flashing.isGeneral(List.of("#000000", "glow"))).isTrue();
    }

    /**
     * Red counts from four fifths of the light, but only where the color changes.
     */
    @Test
    @DisplayName("a saturated red")
    void red() {
        assertThat(Flashing.isRed(List.of("#c81919", "#c81a19"))).isTrue();
        assertThat(Flashing.isRed(List.of("#c81a19", "#c81a1a"))).isFalse();
        assertThat(Flashing.isRed(List.of("#ff0000", "#FF0000"))).isFalse();
        assertThat(Flashing.isRed(List.of("#ff0000"))).isTrue();
        assertThat(Flashing.isRed(List.of("#000000", "#ffffff"))).isFalse();
    }
}
