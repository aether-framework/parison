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
package de.splatgames.parison.glazz2d.npc.check;

import de.splatgames.parison.npc.api.rig.Animation;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What the Glazz2D engine needs from a character's rig, and what a rig lacks of it.
 *
 * <p>The engine draws a character in frames of {@value #FRAME_WIDTH} by {@value #FRAME_HEIGHT} pixels and plays the
 * animations {@code idle} and {@code walk} in the directions {@code down}, {@code left}, {@code right} and {@code up}
 * on its own while the character stands and walks. A rig of another frame size cannot be exported; a missing
 * animation or direction leaves the character frozen or invisible in the game.
 *
 * <p>Every fault has one message in English, German and Japanese ({@link Fault#message(String)}) that says what to
 * change in the rig; {@link Fault#problem(Place, Mention)} reports all of them, and each reader reads the one of
 * their language. Every fault is a warning: the export refuses a rig of another frame size on its own, and the
 * warning is there to say how to repair it before that.
 *
 * <p>The class holds constants and pure functions only and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see RigFitCheck
 */
public final class RigFit {

    /**
     * The width of a frame the engine draws, in pixels.
     */
    public static final int FRAME_WIDTH = 48;

    /**
     * The height of a frame the engine draws, in pixels.
     */
    public static final int FRAME_HEIGHT = 48;

    /**
     * The animations the engine plays on its own, by key.
     */
    @NotNull
    @Unmodifiable
    public static final List<String> REQUIRED_ANIMATIONS = List.of("idle", "walk");

    /**
     * The directions each required animation has, by key.
     */
    @NotNull
    @Unmodifiable
    public static final List<String> REQUIRED_DIRECTIONS = List.of("down", "left", "right", "up");

    /**
     * Not instantiable.
     */
    private RigFit() {
    }

    /**
     * Finds what a rig lacks for the engine: first a wrong frame size, then each missing animation, then each
     * required animation that lacks directions, all its missing directions in one fault.
     *
     * <p>The messages name the rig by the slot {@code {rig}}, which {@link Fault#problem(Place, Mention)} fills
     * with a mention of the rig, so a reader who may not open the rig never reads its name.
     *
     * @param rig the rig
     * @return the faults in that order, empty if the rig fits
     * @throws NullPointerException if {@code rig} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<Fault> faults(@NotNull final RigContent rig) {
        Objects.requireNonNull(rig, "rig");
        final List<Fault> faults = new ArrayList<>();
        if (rig.frameWidth() != FRAME_WIDTH || rig.frameHeight() != FRAME_HEIGHT) {
            final String has = rig.frameWidth() + " × " + rig.frameHeight();
            final String needs = FRAME_WIDTH + " × " + FRAME_HEIGHT;
            faults.add(new Fault(Fault.SIZE, Map.of(
                    "en", "The rig '{rig}' has frames of " + has + " pixels, and Glazz2D exports characters only at "
                            + needs + ". Open the rig and set the width and height under Frame to " + FRAME_WIDTH,
                    "de", "Das Rig „{rig}“ hat Frames von " + has + " Pixeln, Glazz2D exportiert Figuren aber nur in "
                            + needs + ". Öffne das Rig und stelle unter „Frame“ Breite und Höhe auf " + FRAME_WIDTH,
                    "ja", "リグ「{rig}」のフレームは " + has + " ピクセルですが、Glazz2D は " + needs
                            + " のキャラクターしか書き出せません。リグを開き、「フレーム」で幅と高さを " + FRAME_WIDTH
                            + " にしてください")));
        }
        for (final String key : REQUIRED_ANIMATIONS) {
            final Optional<Animation> animation = rig.animation(key);
            if (animation.isEmpty()) {
                faults.add(new Fault(Fault.ANIMATION, Map.of(
                        "en", "The rig '{rig}' has no animation '" + key + "', which Glazz2D plays on its own. Add it "
                                + "under Directions and animations",
                        "de", "Das Rig „{rig}“ hat keine Animation „" + key
                                + "“, die Glazz2D von selbst abspielt. Füge sie unter „Richtungen und Animationen“ "
                                + "hinzu",
                        "ja", "リグ「{rig}」には Glazz2D が自動で再生するアニメーション「" + key
                                + "」がありません。「向きとアニメーション」で追加してください")));
            }
        }
        for (final String key : REQUIRED_ANIMATIONS) {
            final Optional<Animation> animation = rig.animation(key);
            if (animation.isEmpty()) {
                continue;
            }
            final List<String> missing = REQUIRED_DIRECTIONS.stream()
                    .filter(direction -> !animation.get().directions().contains(direction)).toList();
            if (!missing.isEmpty()) {
                final String list = String.join(", ", missing);
                faults.add(new Fault(Fault.DIRECTION, Map.of(
                        "en", "The animation '" + key + "' of the rig '{rig}' lacks the directions " + list,
                        "de", "Der Animation „" + key + "“ des Rigs „{rig}“ fehlen die Richtungen " + list,
                        "ja", "リグ「{rig}」のアニメーション「" + key + "」に向き " + list + " がありません")));
            }
        }
        return List.copyOf(faults);
    }

    /**
     * One thing a rig lacks for the engine.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param code     the problem code: {@link #SIZE}, {@link #ANIMATION} or {@link #DIRECTION}
     * @param messages what is wrong and how to repair it, by language tag: {@code en}, {@code de} and {@code ja},
     *                 each naming the rig by the slot {@code {rig}}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Fault(@NotNull String code, @NotNull @Unmodifiable Map<String, String> messages) {

        /**
         * The code of a frame size the engine does not draw; the export refuses such a rig, the message says how to
         * set the frame size.
         */
        @NotNull
        public static final String SIZE = "glazz2d-rig-size";

        /**
         * The code of a missing required animation.
         */
        @NotNull
        public static final String ANIMATION = "glazz2d-animation-missing";

        /**
         * The code of a required animation without all four directions.
         */
        @NotNull
        public static final String DIRECTION = "glazz2d-direction-missing";

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException     if a component is {@code null}
         * @throws IllegalArgumentException if there is no English message
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Fault {
            Objects.requireNonNull(code, "code");
            messages = Map.copyOf(messages);
            if (!messages.containsKey("en")) {
                throw new IllegalArgumentException("A fault has an English message");
            }
        }

        /**
         * Returns the message in a language, the English one if there is none in it.
         *
         * @param language the language tag, such as {@code de}
         * @return the message
         * @throws NullPointerException if {@code language} is {@code null}
         */
        @NotNull
        public String message(@NotNull final String language) {
            return this.messages.getOrDefault(Objects.requireNonNull(language, "language"), this.messages.get("en"));
        }

        /**
         * Returns the fault as a warning at a place, in every language it is worded in.
         *
         * @param place where the rig is chosen
         * @param rig   the mention of the rig under the key {@code rig}
         * @return the warning
         * @throws NullPointerException     if an argument is {@code null}
         * @throws IllegalArgumentException if the mention's key is not {@code rig}
         */
        @NotNull
        public Problem problem(@NotNull final Place place, @NotNull final Mention rig) {
            Objects.requireNonNull(place, "place");
            if (!"rig".equals(Objects.requireNonNull(rig, "rig").key())) {
                throw new IllegalArgumentException("The rig's mention has the key rig");
            }
            Problem problem = Problem.warning(this.code, place, this.messages.get("en"));
            for (final Map.Entry<String, String> message : new TreeMap<>(this.messages).entrySet()) {
                if (!message.getKey().equals("en")) {
                    problem = problem.translated(message.getKey(), message.getValue());
                }
            }
            return problem.mentioning(rig);
        }
    }
}
