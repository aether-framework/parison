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
package de.splatgames.parison.glazz2d.npc.aspect;

import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.extension.CharacterAspect;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * The engine aspect of a character: what the Glazz2D engine needs to move and show it beyond its look.
 *
 * <p>The aspect is stored on the character as the payload {@code core.glazz2d:engine} and holds:
 * <ul>
 *   <li>{@value #WALK_SPEED} and {@value #RUN_SPEED}: how fast the character walks and runs in the game, in pixels
 *       per second; 60 and 120 by default, the engine's own speeds.</li>
 *   <li>{@value #FOOT_WIDTH} and {@value #FOOT_HEIGHT}: the box around the foot point that collides with the
 *       world, in pixels; 10 by 4 by default, the box the map's walkability uses.</li>
 *   <li>{@value #EMOTE_X} and {@value #EMOTE_Y}: where an emote bubble sits, in pixels from the foot point, right
 *       and down; absent for the engine's own place above the head.</li>
 * </ul>
 * An archetype's aspect is inherited whole by the characters that set none of their own. The Characters module keeps
 * the aspect unchanged in a project without the Glazz2D module, so turning the module off and on again loses
 * nothing.
 *
 * <p>The schedule simulation of the Characters module walks at the character's own walk speed in cells per second;
 * this aspect is what the engine export writes.
 *
 * <p>The class holds constants and pure functions only and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see Glazz2dModule#ENGINE
 */
public final class EngineAspect {

    /**
     * The field of the walk speed, in pixels per second.
     */
    @NotNull
    public static final String WALK_SPEED = "walk_speed";

    /**
     * The field of the run speed, in pixels per second.
     */
    @NotNull
    public static final String RUN_SPEED = "run_speed";

    /**
     * The field of the foot box's width, in pixels.
     */
    @NotNull
    public static final String FOOT_WIDTH = "foot_width";

    /**
     * The field of the foot box's height, in pixels.
     */
    @NotNull
    public static final String FOOT_HEIGHT = "foot_height";

    /**
     * The field of the emote bubble's offset to the right of the foot point, in pixels.
     */
    @NotNull
    public static final String EMOTE_X = "emote_x";

    /**
     * The field of the emote bubble's offset below the foot point, in pixels; negative is above.
     */
    @NotNull
    public static final String EMOTE_Y = "emote_y";

    /**
     * The engine's walk speed, in pixels per second.
     */
    public static final double DEFAULT_WALK_SPEED = 60;

    /**
     * The engine's run speed, in pixels per second.
     */
    public static final double DEFAULT_RUN_SPEED = 120;

    /**
     * The width of the engine's foot box, in pixels: the box the map's walkability tests.
     */
    public static final int DEFAULT_FOOT_WIDTH = 10;

    /**
     * The height of the engine's foot box, in pixels.
     */
    public static final int DEFAULT_FOOT_HEIGHT = 4;

    /**
     * The fastest speed the aspect accepts, in pixels per second.
     */
    public static final double MAX_SPEED = 960;

    /**
     * The largest foot box side and emote offset the aspect accepts, in pixels.
     */
    public static final int MAX_OFFSET = 256;

    /**
     * The aspect's fields.
     */
    @NotNull
    public static final FieldSchema SCHEMA = FieldSchema.of(
            speed(WALK_SPEED, text("Walk speed", "Gehtempo", "歩く速さ"), DEFAULT_WALK_SPEED),
            speed(RUN_SPEED, text("Run speed", "Lauftempo", "走る速さ"), DEFAULT_RUN_SPEED),
            Field.of(FOOT_WIDTH, text("Foot box width", "Breite der Fußbox", "足元の判定の幅"), FieldType.INT)
                    .withUnit("px").withBounds(1, MAX_OFFSET)
                    .withDefault(JsonNodeFactory.instance.numberNode(DEFAULT_FOOT_WIDTH)),
            Field.of(FOOT_HEIGHT, text("Foot box height", "Höhe der Fußbox", "足元の判定の高さ"), FieldType.INT)
                    .withUnit("px").withBounds(1, MAX_OFFSET)
                    .withDefault(JsonNodeFactory.instance.numberNode(DEFAULT_FOOT_HEIGHT)),
            Field.of(EMOTE_X, text("Emote offset right", "Emote-Versatz nach rechts", "エモートの右へのずれ"),
                    FieldType.INT).withUnit("px").withBounds(-MAX_OFFSET, MAX_OFFSET),
            Field.of(EMOTE_Y, text("Emote offset down", "Emote-Versatz nach unten", "エモートの下へのずれ"),
                    FieldType.INT).withUnit("px").withBounds(-MAX_OFFSET, MAX_OFFSET));

    /**
     * The aspect as the Characters module lists it: inherited, with the fields above and their defaults.
     */
    @NotNull
    public static final CharacterAspect ASPECT = CharacterAspect.of(Glazz2dModule.ENGINE,
            Glazz2dModule.EngineData.CURRENT, text("Glazz2D engine", "Glazz2D-Engine", "Glazz2D エンジン"))
            .withSchema(SCHEMA);

    /**
     * Not instantiable.
     */
    private EngineAspect() {
    }

    /**
     * Reads the engine values of a character from its aspects, the engine's defaults for what it does not set.
     *
     * @param aspects the character's resolved aspects, of every module
     * @return the values
     * @throws NullPointerException if {@code aspects} or an element is {@code null}
     */
    @NotNull
    public static Values of(@NotNull final List<ContributedPayload> aspects) {
        Objects.requireNonNull(aspects, "aspects");
        for (final ContributedPayload aspect : aspects) {
            if (Objects.requireNonNull(aspect, "aspect").type().equals(Glazz2dModule.ENGINE)) {
                return read(aspect.data());
            }
        }
        return Values.DEFAULT;
    }

    /**
     * Reads the engine values from the aspect's data, the engine's defaults for a missing or unfit value.
     *
     * @param data the aspect's data
     * @return the values
     * @throws NullPointerException if {@code data} is {@code null}
     */
    @NotNull
    public static Values read(@NotNull final JsonNode data) {
        Objects.requireNonNull(data, "data");
        return new Values(speed(data, WALK_SPEED, DEFAULT_WALK_SPEED), speed(data, RUN_SPEED, DEFAULT_RUN_SPEED),
                side(data, FOOT_WIDTH).orElse(DEFAULT_FOOT_WIDTH),
                side(data, FOOT_HEIGHT).orElse(DEFAULT_FOOT_HEIGHT),
                offset(data, EMOTE_X), offset(data, EMOTE_Y));
    }

    /**
     * Makes a speed field.
     *
     * @param id    the field's key
     * @param label the field's name
     * @param value the default
     * @return the field
     */
    @NotNull
    private static Field speed(@NotNull final String id, @NotNull final LocalizedText label, final double value) {
        return Field.of(id, label, FieldType.FLOAT).withUnit("px/s").withBounds(1, MAX_SPEED)
                .withDefault(JsonNodeFactory.instance.numberNode(value));
    }

    /**
     * Reads a speed.
     *
     * @param data     the aspect's data
     * @param id       the field
     * @param fallback the default
     * @return the speed, or the default if it is missing or outside 1 to {@link #MAX_SPEED}
     */
    private static double speed(@NotNull final JsonNode data, @NotNull final String id, final double fallback) {
        final JsonNode value = data.get(id);
        if (value == null || !value.isNumber()) {
            return fallback;
        }
        final double speed = value.asDouble();
        return speed >= 1 && speed <= MAX_SPEED ? speed : fallback;
    }

    /**
     * Reads a foot box side.
     *
     * @param data the aspect's data
     * @param id   the field
     * @return the side, or empty if it is missing or outside 1 to {@link #MAX_OFFSET}
     */
    @NotNull
    private static Optional<Integer> side(@NotNull final JsonNode data, @NotNull final String id) {
        final OptionalInt value = offset(data, id);
        return value.isPresent() && value.getAsInt() >= 1 ? Optional.of(value.getAsInt()) : Optional.empty();
    }

    /**
     * Reads an offset.
     *
     * @param data the aspect's data
     * @param id   the field
     * @return the offset, or empty if it is missing, not a whole number or outside the bounds
     */
    @NotNull
    private static OptionalInt offset(@NotNull final JsonNode data, @NotNull final String id) {
        final JsonNode value = data.get(id);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            return OptionalInt.empty();
        }
        final int offset = value.asInt();
        return Math.abs(offset) <= MAX_OFFSET ? OptionalInt.of(offset) : OptionalInt.empty();
    }

    /**
     * Makes a text in English, German and Japanese.
     *
     * @param english  the English text
     * @param german   the German text
     * @param japanese the Japanese text
     * @return the text
     */
    @NotNull
    private static LocalizedText text(@NotNull final String english, @NotNull final String german,
                                      @NotNull final String japanese) {
        return LocalizedText.of(english, Map.of("de", german, "ja", japanese));
    }

    /**
     * The engine values of one character.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param walkSpeed  the walk speed, in pixels per second
     * @param runSpeed   the run speed, in pixels per second
     * @param footWidth  the foot box's width, in pixels
     * @param footHeight the foot box's height, in pixels
     * @param emoteX     the emote bubble's offset to the right of the foot point, or empty for the engine's place
     * @param emoteY     the emote bubble's offset below the foot point, or empty for the engine's place
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Values(double walkSpeed, double runSpeed, int footWidth, int footHeight,
                         @NotNull OptionalInt emoteX, @NotNull OptionalInt emoteY) {

        /**
         * The engine's defaults: 60 and 120 pixels per second, a foot box of 10 by 4, the emote above the head.
         */
        @NotNull
        public static final Values DEFAULT = new Values(DEFAULT_WALK_SPEED, DEFAULT_RUN_SPEED,
                DEFAULT_FOOT_WIDTH, DEFAULT_FOOT_HEIGHT, OptionalInt.empty(), OptionalInt.empty());

        /**
         * Validates the components.
         *
         * @throws NullPointerException if an offset is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Values {
            Objects.requireNonNull(emoteX, "emoteX");
            Objects.requireNonNull(emoteY, "emoteY");
        }
    }
}
