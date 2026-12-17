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

package de.splatgames.parison.cutscene.api.scene;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.api.internal.StoredCodec;
import de.splatgames.parison.cutscene.api.internal.StoredObject;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What all scenes of a project share: how large the game's picture is, which character stands in for the player while
 * somebody writes a scene, and how fast people read what is said.
 *
 * <p>Each may be missing, and scenes work without them. A value stored with fields this version does not know keeps
 * them and writes them back. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneSettings {

    /**
     * The highest reading speed, in letters a second.
     */
    public static final int MAX_READING_SPEED = 200;

    /**
     * The names of the known fields.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> FIELDS = Set.of("picture", "player", "reading");

    /**
     * Reads and writes the settings: {@code {"picture": {"width": 480, "height": 270}, "player": {"document": id},
     * "reading": 15}}.
     */
    @NotNull
    public static final Codec<SceneSettings> CODEC = new StoredCodec<>("settings", SceneSettings::write,
            SceneSettings::read);

    /**
     * Settings in which nobody has chosen anything.
     */
    @NotNull
    public static final SceneSettings EMPTY = new SceneSettings(null, null, null, StoredObject.empty(FIELDS));

    /**
     * The size of the picture, or {@code null}.
     */
    @Nullable
    private final Picture picture;

    /**
     * Who stands in for the player, or {@code null}.
     */
    @Nullable
    private final CharacterRef player;

    /**
     * How many letters people read in a second, or {@code null} if nobody chose it.
     */
    @Nullable
    private final Double reading;

    /**
     * What was stored beside it.
     */
    @NotNull
    private final StoredObject rest;

    /**
     * Creates the settings.
     *
     * @param picture the size of the picture, or {@code null}
     * @param player  who stands in for the player, or {@code null}
     * @param reading how many letters people read in a second, or {@code null}
     * @param rest    what was stored beside it
     */
    private SceneSettings(@Nullable final Picture picture, @Nullable final CharacterRef player,
                          @Nullable final Double reading, @NotNull final StoredObject rest) {
        this.picture = picture;
        this.player = player;
        this.reading = reading;
        this.rest = rest;
    }

    /**
     * Returns the settings with another picture size.
     *
     * @param size the size, or {@code null} for none
     * @return the settings
     */
    @NotNull
    @Contract("_ -> new")
    public SceneSettings withPicture(@Nullable final Picture size) {
        return new SceneSettings(size, this.player, this.reading, this.rest.without("picture"));
    }

    /**
     * Returns the settings with another stand-in for the player.
     *
     * @param character the character, or {@code null} for none
     * @return the settings
     */
    @NotNull
    @Contract("_ -> new")
    public SceneSettings withPlayer(@Nullable final CharacterRef character) {
        return new SceneSettings(this.picture, character, this.reading, this.rest.without("player"));
    }

    /**
     * Returns how large the game's picture is.
     *
     * @return the size; empty if nobody chose one or the stored one cannot be read
     */
    @NotNull
    public Optional<Picture> picture() {
        return Optional.ofNullable(this.picture);
    }

    /**
     * Returns the settings with another reading speed.
     *
     * @param speed how many letters people read in a second, above 0 and at most {@value #MAX_READING_SPEED}, or
     *              {@code null} for none
     * @return the settings
     * @throws IllegalArgumentException if the speed is not in that range
     */
    @NotNull
    @Contract("_ -> new")
    public SceneSettings withReadingSpeed(@Nullable final Double speed) {
        if (speed != null && !isSpeed(speed)) {
            throw new IllegalArgumentException("People read more than 0 and at most " + MAX_READING_SPEED
                    + " letters a second, not " + speed);
        }
        return new SceneSettings(this.picture, this.player, speed, this.rest.without("reading"));
    }

    /**
     * Returns how many letters people read in a second. A scene that is played without a player goes on by it.
     *
     * @return the speed; empty if nobody chose one or the stored one cannot be read
     */
    @NotNull
    public Optional<Double> readingSpeed() {
        return Optional.ofNullable(this.reading);
    }

    /**
     * Tells whether somebody can read at a speed.
     *
     * @param speed how many letters in a second
     * @return whether it is above 0 and at most {@link #MAX_READING_SPEED}
     */
    private static boolean isSpeed(final double speed) {
        return speed > 0 && speed <= MAX_READING_SPEED;
    }

    /**
     * Reads a reading speed.
     *
     * @param node the stored value
     * @return the speed
     * @throws IllegalArgumentException if it is no number somebody can read at
     */
    @NotNull
    private static Double speed(@NotNull final JsonNode node) {
        if (!node.isNumber() || !isSpeed(node.doubleValue())) {
            throw new IllegalArgumentException("Nobody reads at a speed of " + node);
        }
        return node.doubleValue();
    }

    /**
     * Returns the character shown for the player. It stands in while a scene is written and is never exported.
     *
     * @return the character; empty if nobody chose one or the stored one cannot be read
     */
    @NotNull
    public Optional<CharacterRef> player() {
        return Optional.ofNullable(this.player);
    }

    /**
     * Writes the settings.
     *
     * @param settings the settings
     * @return their JSON
     */
    @NotNull
    private static ObjectNode write(@NotNull final SceneSettings settings) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        if (settings.picture != null) {
            node.putObject("picture").put("width", settings.picture.width).put("height", settings.picture.height);
        }
        if (settings.player != null) {
            node.set("player", StoredObject.encode(CharacterRef.CODEC, settings.player));
        }
        if (settings.reading != null) {
            node.set("reading", StoredObject.number(settings.reading));
        }
        return settings.rest.write(node);
    }

    /**
     * Reads settings. A value that cannot be read is left out and kept.
     *
     * @param node the JSON
     * @return the settings
     * @throws IllegalArgumentException if the JSON is no object
     */
    @NotNull
    private static SceneSettings read(@NotNull final JsonNode node) {
        final StoredObject stored = StoredObject.of(node, FIELDS);
        return new SceneSettings(stored.read("picture", Picture::read), stored.read("player", CharacterRef.CODEC),
                stored.read("reading", SceneSettings::speed), stored);
    }

    /**
     * Tells whether another object holds the same settings.
     *
     * @param other the object, or {@code null}
     * @return {@code true} if it is stored the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final SceneSettings that && write(this).equals(write(that));
    }

    /**
     * Returns a hash of the known values.
     *
     * @return the hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.picture, this.player, this.reading);
    }

    /**
     * Returns the settings as they are stored, for messages.
     *
     * @return their JSON
     */
    @NotNull
    @Override
    public String toString() {
        return write(this).toString();
    }

    /**
     * The size of the game's picture in pixels, before it is scaled to a screen.
     *
     * @param width  the width, more than 0
     * @param height the height, more than 0
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Picture(int width, int height) {

        /**
         * Checks the size.
         *
         * @throws IllegalArgumentException if a side is not more than 0
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Picture {
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("A picture is larger than 0, unlike " + width + " x " + height);
            }
        }

        /**
         * Reads a size.
         *
         * @param node the JSON
         * @return the size
         * @throws IllegalArgumentException if a side is missing, no whole number or not more than 0
         */
        @NotNull
        private static Picture read(@NotNull final JsonNode node) {
            final StoredObject stored = StoredObject.of(node, Set.of("width", "height"));
            return new Picture(stored.whole("width", 1).orElse(0), stored.whole("height", 1).orElse(0));
        }
    }
}
