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

package de.splatgames.parison.cutscene.export;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A yes to flashing holds for exactly the flashing it was given to: the same numbers in any order keep it, other
 * numbers ask again, and a scene that does not flash needs none.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FlashingConsentTest {

    /**
     * The id of the scene the yes is given to.
     */
    private static final String SCENE = "0193b0a0-0000-7000-8000-00000000aaaa";

    /**
     * The token follows the numbers, not the order.
     */
    @Test
    @DisplayName("a yes is asked again when the numbers change")
    void token() {
        final Problem strobe = flashing("a", "This flashes up to 6 times within one second over 40 % of the picture.");
        final Problem red = Problem.warning("red-flashing", place("b"), "This flashes red up to 4 times.");
        final Problem other = Problem.warning("never-plays", place("c"), "never");
        assertThat(FlashingConsent.token(SCENE, List.of(other))).isEmpty();
        assertThat(FlashingConsent.token(SCENE, List.of(strobe, red, other)))
                .isEqualTo(FlashingConsent.token(SCENE, List.of(red, strobe)));
        final Problem faster = flashing("a", "This flashes up to 8 times within one second over 40 % of the picture.");
        assertThat(FlashingConsent.token(SCENE, List.of(faster, red)))
                .isNotEqualTo(FlashingConsent.token(SCENE, List.of(strobe, red)));
        assertThat(FlashingConsent.token(SCENE, List.of(strobe)).orElseThrow()).hasSize(16);
    }

    /**
     * A yes given to one scene never holds for another scene with exactly the same flashing.
     */
    @Test
    @DisplayName("a yes holds for its own scene only")
    void boundToTheScene() {
        final Problem strobe = flashing("a", "This flashes up to 6 times within one second over 40 % of the picture.");

        assertThat(FlashingConsent.token(SCENE, List.of(strobe)))
                .isNotEqualTo(FlashingConsent.token("0193b0a0-0000-7000-8000-00000000bbbb", List.of(strobe)));
    }

    /**
     * Returns a flashing problem.
     *
     * @param step    the step
     * @param message the message with its numbers
     * @return the problem
     */
    @NotNull
    private static Problem flashing(@NotNull final String step, @NotNull final String message) {
        return Problem.warning("flashing", place(step), message);
    }

    /**
     * Returns the place of a step.
     *
     * @param step the step
     * @return the place
     */
    @NotNull
    private static Place place(@NotNull final String step) {
        return Place.of(DocumentRef.of("scene"), DocumentPath.ROOT.property("steps").element(step));
    }
}
