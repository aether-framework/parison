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

package de.splatgames.parison.module.api.media;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One checked step of a scene, as part of an {@link IllustrationDefinition}.
 *
 * <p>The durations of the motions are fixed here, so a scene lasts the same on every server and the bound on its
 * length can be checked when the module is declared; only a hold has the length the module gives it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kind   what happens
 * @param layer  the layer it happens to: the target of {@link Kind#POINT_TO}, the layer of {@link Kind#LAYER_IN} and
 *               {@link Kind#LAYER_OUT}, the layer that disappears in a {@link Kind#SWAP}; {@code null} for the other
 *               kinds
 * @param to     the layer that appears in a {@link Kind#SWAP}; {@code null} for the other kinds
 * @param millis how long the step lasts in milliseconds, {@code 0} for {@link Kind#STILL}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IllustrationSpec
 */
public record SceneStep(@NotNull Kind kind, @Nullable String layer, @Nullable String to, int millis) {

    /**
     * How long the pointer takes to move to a layer, in milliseconds.
     */
    public static final int POINT_TO_MILLIS = 600;

    /**
     * How long a click takes, in milliseconds.
     */
    public static final int CLICK_MILLIS = 300;

    /**
     * How long a layer takes to appear or disappear, in milliseconds.
     */
    public static final int LAYER_MILLIS = 400;

    /**
     * How long a swap of two layers takes, in milliseconds.
     */
    public static final int SWAP_MILLIS = 500;

    /**
     * The shortest hold, in milliseconds.
     */
    public static final int MIN_HOLD_MILLIS = 100;

    /**
     * The longest hold, in milliseconds.
     */
    public static final int MAX_HOLD_MILLIS = 4000;

    /**
     * The most steps of a scene, the still frame included.
     */
    public static final int MAX_STEPS = 24;

    /**
     * The longest pass of a scene, in milliseconds.
     */
    public static final int MAX_SCENE_MILLIS = 12_000;

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code kind} is {@code null}, or a layer the kind needs is
     * @throws IllegalArgumentException if a layer is given that the kind does not take, or the duration is not the
     *                                  kind's
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SceneStep {
        Objects.requireNonNull(kind, "kind");
        if (kind.layers() >= 1) {
            Objects.requireNonNull(layer, "layer");
        } else if (layer != null) {
            throw new IllegalArgumentException("A " + kind.wireName() + " step takes no layer");
        }
        if (kind.layers() == 2) {
            Objects.requireNonNull(to, "to");
        } else if (to != null) {
            throw new IllegalArgumentException("A " + kind.wireName() + " step takes no second layer");
        }
        if (kind == Kind.HOLD ? millis < MIN_HOLD_MILLIS || millis > MAX_HOLD_MILLIS : millis != kind.millis()) {
            throw new IllegalArgumentException("A " + kind.wireName() + " step cannot last " + millis + " ms");
        }
    }

    /**
     * What a step of a scene does.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * The pointer moves to the middle of a layer.
         */
        POINT_TO(1, POINT_TO_MILLIS),

        /**
         * The pointer presses where it is.
         */
        CLICK(0, CLICK_MILLIS),

        /**
         * A layer appears.
         */
        LAYER_IN(1, LAYER_MILLIS),

        /**
         * A layer disappears.
         */
        LAYER_OUT(1, LAYER_MILLIS),

        /**
         * One layer disappears while another appears in its place.
         */
        SWAP(2, SWAP_MILLIS),

        /**
         * Nothing moves for a while; the length is the module's.
         */
        HOLD(0, -1),

        /**
         * The moment that stands for the scene; it takes no time.
         */
        STILL(0, 0);

        /**
         * How many layers the step names.
         */
        private final int layers;

        /**
         * The fixed duration in milliseconds, {@code -1} for a hold.
         */
        private final int millis;

        /**
         * Creates a kind.
         *
         * @param layers how many layers the step names
         * @param millis the fixed duration, {@code -1} for a hold
         */
        Kind(final int layers, final int millis) {
            this.layers = layers;
            this.millis = millis;
        }

        /**
         * Returns how many layers a step of this kind names.
         *
         * @return {@code 0}, {@code 1} or {@code 2}
         */
        public int layers() {
            return this.layers;
        }

        /**
         * Returns the fixed duration of a step of this kind.
         *
         * @return the duration in milliseconds; {@code -1} for {@link #HOLD}, whose duration the module gives
         */
        public int millis() {
            return this.millis;
        }

        /**
         * Returns the name the step has in the browser, in camel case: {@code pointTo}, {@code click},
         * {@code layerIn}, {@code layerOut}, {@code swap}, {@code hold} or {@code still}.
         *
         * @return the name
         */
        @NotNull
        public String wireName() {
            final String[] words = this.name().toLowerCase(Locale.ROOT).split("_", -1);
            final StringBuilder name = new StringBuilder(words[0]);
            for (int index = 1; index < words.length; index++) {
                name.append(Character.toUpperCase(words[index].charAt(0))).append(words[index], 1,
                        words[index].length());
            }
            return name.toString();
        }
    }
}
