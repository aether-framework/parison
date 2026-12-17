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

import static de.splatgames.parison.cutscene.check.Checked.check;
import static de.splatgames.parison.cutscene.check.Checked.checkWithoutWorld;
import static de.splatgames.parison.cutscene.check.Checked.flash;
import static de.splatgames.parison.cutscene.check.Checked.pause;
import static de.splatgames.parison.cutscene.check.Checked.scene;
import static de.splatgames.parison.cutscene.check.Checked.strobe;
import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.scene.Inside;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.FlagRef;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The flashing check at each of its limits: more than three flashes in one second, a fifth of the picture, a change
 * of a tenth in luminance with the darker side below 0.8, and a saturated red; steps that run together counted
 * together, add-on steps included, and steps that never run together never added up.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FlashingTest {

    /**
     * Three flashes in a second are allowed, four are not.
     */
    @Test
    @DisplayName("more than three flashes a second")
    void moreThanThree() {
        assertThat(check(scene(flash("a", 3, 1, 300).build()), "flashing")).isEmpty();
        assertThat(check(scene(flash("a", 4, 1, 300).build()), "flashing"))
                .containsExactly("WARNING flashing /steps/{a}");
    }

    /**
     * Four flashes spread over one second still fall into it; spread over 1.4 seconds, no second holds more than
     * three.
     */
    @Test
    @DisplayName("the flashes of a long step are spread over it")
    void spread() {
        assertThat(check(scene(flash("a", 4, 1, 1_000).build()), "flashing")).hasSize(1);
        assertThat(check(scene(flash("a", 4, 1, 1_400).build()), "flashing")).isEmpty();
    }

    /**
     * A fifth of the picture counts, less does not.
     */
    @Test
    @DisplayName("a fifth of the picture")
    void area() {
        assertThat(check(scene(flash("a", 4, 0.19, 300).build()), "flashing")).isEmpty();
        assertThat(check(scene(flash("a", 4, 0.2, 300).build()), "flashing")).hasSize(1);
    }

    /**
     * Two steps that run together are counted together, an add-on's among them; with time between them they are
     * not.
     */
    @Test
    @DisplayName("steps that run together, add-ons included")
    void together() {
        assertThat(check(scene(flash("a", 2, 1, 300).holds(false).build(),
                strobe("b", 2, "#ffffff", "#000000").build()), "flashing"))
                .containsExactly("WARNING flashing /steps/{a}", "WARNING flashing /steps/{b}");
        assertThat(check(scene(flash("a", 2, 1, 300).build(), pause("w", 2_000),
                strobe("b", 2, "#ffffff", "#000000").build()), "flashing")).isEmpty();
    }

    /**
     * Two flashes one after the other are one burst for the eye: two flashes in 300 milliseconds and two more in the
     * next 300 are four in a second, though neither step alone goes over three; three in each of two seconds stay
     * within the limit.
     */
    @Test
    @DisplayName("neighboring flashes count together")
    void neighbors() {
        assertThat(check(scene(flash("a", 2, 1, 300).build(), flash("b", 2, 1, 300).build()), "flashing"))
                .containsExactly("WARNING flashing /steps/{a}", "WARNING flashing /steps/{b}");
        assertThat(check(scene(flash("a", 3, 1, 1_000).build(), flash("b", 3, 1, 1_000).build()), "flashing"))
                .isEmpty();
    }

    /**
     * Without a world no timeline can be worked out; neighboring flashes are still counted together, laid one after
     * the other in their own lengths, and a wait between them that is long enough still keeps them apart.
     */
    @Test
    @DisplayName("neighboring flashes count together without a timeline")
    void neighborsUntimed() {
        assertThat(checkWithoutWorld(scene(flash("a", 2, 1, 300).build(), flash("b", 2, 1, 300).build()),
                "flashing")).containsExactly("WARNING flashing /steps/{a}", "WARNING flashing /steps/{b}");
        assertThat(checkWithoutWorld(scene(flash("a", 3, 1, 1_000).build(), flash("b", 3, 1, 1_000).build()),
                "flashing")).isEmpty();
        assertThat(checkWithoutWorld(scene(flash("a", 2, 1, 300).build(), pause("w", 2_000),
                flash("b", 2, 1, 300).build()), "flashing")).isEmpty();
    }

    /**
     * The two ways of an "if" never run together, so their flashes are not added up; a flash beside the "if" is
     * added to the larger way.
     */
    @Test
    @DisplayName("ways that never run together")
    void ways() {
        final SceneStep branch = SceneStep.builder("if", CoreSteps.IF.step(new If(
                Terms.flag(FlagRef.of("world", Checked.FLAG))))).holds(false).build();
        final SceneStep then = flash("t", 2, 1, 300).inside(new Inside("if", If.THEN)).build();
        final SceneStep otherwise = flash("e", 2, 1, 300).inside(new Inside("if", If.ELSE)).build();
        assertThat(check(scene(branch, then, otherwise), "flashing")).isEmpty();
        assertThat(check(scene(flash("x", 2, 1, 300).holds(false).build(), branch, then, otherwise), "flashing"))
                .contains("WARNING flashing /steps/{x}");
    }

    /**
     * Between two known colors the luminance must change by a tenth: gray 89 is just below it, gray 90 just above.
     */
    @Test
    @DisplayName("a tenth of luminance")
    void luminance() {
        assertThat(check(scene(strobe("a", 4, "#000000", "#595959").build()), "flashing")).isEmpty();
        assertThat(check(scene(strobe("a", 4, "#000000", "#5a5a5a").build()), "flashing")).hasSize(1);
    }

    /**
     * The darker side must lie below 0.8: gray 231 is 0.799, gray 232 is 0.807.
     */
    @Test
    @DisplayName("the darker side below 0.8")
    void darker() {
        assertThat(check(scene(strobe("a", 4, "#ffffff", "#e8e8e8").build()), "flashing")).isEmpty();
        assertThat(check(scene(strobe("a", 4, "#ffffff", "#e7e7e7").build()), "flashing")).hasSize(1);
    }

    /**
     * A saturated red flashes even where the luminance hardly changes: red over red, plus green and blue, of
     * exactly 0.8 counts, a little less does not.
     */
    @Test
    @DisplayName("a saturated red")
    void red() {
        assertThat(check(scene(strobe("a", 4, "#c81a19", "#c81a1a").build()), "flashing", "red-flashing"))
                .isEmpty();
        assertThat(check(scene(strobe("a", 4, "#c81919", "#c81a19").build()), "flashing", "red-flashing"))
                .containsExactly("WARNING red-flashing /steps/{a}");
    }

    /**
     * Where one side of the flash is the picture beneath, nobody knows its luminance, so it counts.
     */
    @Test
    @DisplayName("an unknown side counts")
    void unknownSide() {
        assertThat(check(scene(flash("a", 4, 1, 300).build()))).containsExactly("WARNING flashing /steps/{a}");
    }
}
