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

package de.splatgames.parison.cutscene.api.step;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * How a step makes the picture flash, for the check that warns of flashing that can cause seizures.
 *
 * <p>A step that lights the picture up, darkens it or makes it flicker says so with
 * {@link StepKind.Draft#flashes(java.util.function.Function)}. Parison spreads the changes evenly over the step's
 * length, adds those of every step that runs at the same time, and warns where more than three flashes fall into one
 * second over a fifth of the picture or more. It never calls a scene safe: what a map or a figure does on its own is
 * not measured.
 *
 * <pre>{@code
 * StepKind.of(Lightning.TYPE, title)
 *         .fields(schema)
 *         .flashes(data -> Flashes.times(data.strikes(), 1.0).between("#ffffff", "#101020"))
 *         .changesNothing();
 * }</pre>
 *
 * @param changes how often the picture changes from one extreme to the other; a flash is two changes, there and
 *                back
 * @param area    how much of the picture changes, from 0 to 1
 * @param colors  the colors of the extremes, such as {@code "#ffffff"}: none or one where the other extreme is the
 *                picture beneath, which nobody knows before the game runs; a color that cannot be read counts as
 *                unknown
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Flashes(int changes, double area, @NotNull @Unmodifiable List<String> colors) {

    /**
     * A step that does not flash.
     */
    @NotNull
    public static final Flashes NONE = new Flashes(0, 0, List.of());

    /**
     * Checks and copies the components.
     *
     * @throws NullPointerException     if {@code colors} or one of them is {@code null}
     * @throws IllegalArgumentException if {@code changes} is negative, {@code area} is outside 0 to 1, or more than
     *                                  two colors are given
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Flashes {
        if (changes < 0) {
            throw new IllegalArgumentException("The picture changes zero times or more, not " + changes);
        }
        if (!(area >= 0 && area <= 1)) {
            throw new IllegalArgumentException("The area of a flash is from 0 to 1 of the picture, not " + area);
        }
        colors = List.copyOf(colors);
        if (colors.size() > 2) {
            throw new IllegalArgumentException("A flash goes between two colors, not " + colors.size());
        }
    }

    /**
     * Returns flashes there and back again.
     *
     * @param times how often the picture flashes; 0 or more
     * @param area  how much of the picture flashes, from 0 to 1
     * @return the flashes, between the picture beneath and an unknown color
     * @throws IllegalArgumentException if a number is out of its range
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Flashes times(final int times, final double area) {
        if (times < 0 || times > Integer.MAX_VALUE / 2) {
            throw new IllegalArgumentException("A picture flashes zero times or more, not " + times);
        }
        return new Flashes(times * 2, area, List.of());
    }

    /**
     * Returns single changes, such as a fade that covers the picture and does not come back by itself.
     *
     * @param changes how often the picture changes from one extreme to the other; 0 or more
     * @param area    how much of the picture changes, from 0 to 1
     * @return the changes, between the picture beneath and an unknown color
     * @throws IllegalArgumentException if a number is out of its range
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Flashes changes(final int changes, final double area) {
        return new Flashes(changes, area, List.of());
    }

    /**
     * Returns these flashes between known colors.
     *
     * @param extremes one color, where the other extreme is the picture beneath, or two
     * @return the flashes with these colors
     * @throws NullPointerException     if {@code extremes} or a color is {@code null}
     * @throws IllegalArgumentException if more than two colors are given
     */
    @NotNull
    @Contract("_ -> new")
    public Flashes between(@NotNull final String... extremes) {
        return new Flashes(this.changes, this.area, List.of(Objects.requireNonNull(extremes, "extremes")));
    }
}
