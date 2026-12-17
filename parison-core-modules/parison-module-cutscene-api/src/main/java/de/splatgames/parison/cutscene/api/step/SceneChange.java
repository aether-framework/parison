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

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.schedule.Facing;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One thing that is different after a step: in the world, or on the stage.
 *
 * <p>Ask a change for the kind you know; later versions add kinds:
 *
 * {@snippet lang=java :
 * change.as(SceneChange.WORLD).ifPresent(effect -> remember(effect));
 * change.as(SceneChange.LEFT).ifPresent(who -> stage.remove(who));
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneChange {

    /**
     * The world changed: a flag, a variable, the time, a fact.
     */
    @NotNull
    public static final Kind<Effect> WORLD = new Kind<>("world", Effect.class);

    /**
     * Somebody stands somewhere now.
     */
    @NotNull
    public static final Kind<Placed> PLACED = new Kind<>("placed", Placed.class);

    /**
     * Somebody looks another way now, and stands where they stood.
     */
    @NotNull
    public static final Kind<Turned> TURNED = new Kind<>("turned", Turned.class);

    /**
     * Somebody is gone; the value is the id of the cast member.
     */
    @NotNull
    public static final Kind<String> LEFT = new Kind<>("left", String.class);

    /**
     * The scene goes on at another map.
     */
    @NotNull
    public static final Kind<DocumentRef> MAP = new Kind<>("map", DocumentRef.class);

    /**
     * Nobody knows what changed; the value says why, such as "runs a script of your game". Everything after it that
     * depends on the world is not known either.
     */
    @NotNull
    public static final Kind<LocalizedText> UNKNOWN = new Kind<>("unknown", LocalizedText.class);

    /**
     * The kind.
     */
    @NotNull
    private final Kind<?> kind;

    /**
     * The value, of the kind's type.
     */
    @NotNull
    private final Object value;

    /**
     * Creates a change.
     *
     * @param <V>   the value type
     * @param kind  the kind
     * @param value the value
     */
    private <V> SceneChange(@NotNull final Kind<V> kind, @NotNull final V value) {
        this.kind = kind;
        this.value = value;
    }

    /**
     * Returns a change of the world.
     *
     * @param effect what changes
     * @return the change
     * @throws NullPointerException if {@code effect} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static SceneChange world(@NotNull final Effect effect) {
        return new SceneChange(WORLD, Objects.requireNonNull(effect, "effect"));
    }

    /**
     * Returns the change "somebody stands there now", who keeps looking the way they did.
     *
     * @param who the id of the cast member
     * @param at  where they stand
     * @return the change
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static SceneChange placed(@NotNull final String who, @NotNull final Spot at) {
        return new SceneChange(PLACED, new Placed(who, at, Optional.empty()));
    }

    /**
     * Returns the change "somebody stands there now and looks that way".
     *
     * @param who    the id of the cast member
     * @param at     where they stand
     * @param facing which way they look
     * @return the change
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static SceneChange placed(@NotNull final String who, @NotNull final Spot at,
                                     @NotNull final Facing facing) {
        return new SceneChange(PLACED, new Placed(who, at, Optional.of(facing)));
    }

    /**
     * Returns the change "somebody looks that way now".
     *
     * @param who    the id of the cast member
     * @param facing which way they look
     * @return the change
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static SceneChange turned(@NotNull final String who, @NotNull final Facing facing) {
        return new SceneChange(TURNED, new Turned(who, Optional.of(facing), Optional.empty()));
    }

    /**
     * Returns the change "somebody looks at that spot now".
     *
     * @param who    the id of the cast member
     * @param toward what they look at
     * @return the change
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static SceneChange turned(@NotNull final String who, @NotNull final Spot toward) {
        return new SceneChange(TURNED, new Turned(who, Optional.empty(), Optional.of(toward)));
    }

    /**
     * Returns the change "somebody is gone".
     *
     * @param who the id of the cast member
     * @return the change
     * @throws NullPointerException if {@code who} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static SceneChange left(@NotNull final String who) {
        return new SceneChange(LEFT, Objects.requireNonNull(who, "who"));
    }

    /**
     * Returns the change "the scene goes on at another map".
     *
     * @param map the map
     * @return the change
     * @throws NullPointerException if {@code map} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static SceneChange map(@NotNull final DocumentRef map) {
        return new SceneChange(MAP, Objects.requireNonNull(map, "map"));
    }

    /**
     * Returns the change nobody knows.
     *
     * @param why why not, such as "Runs a script of your game"
     * @return the change
     * @throws NullPointerException if {@code why} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static SceneChange unknown(@NotNull final LocalizedText why) {
        return new SceneChange(UNKNOWN, Objects.requireNonNull(why, "why"));
    }

    /**
     * Returns the value if this change is of a kind.
     *
     * @param <V>    the value type
     * @param wanted the kind
     * @return the value, or empty if the change is of another kind
     * @throws NullPointerException if {@code wanted} is {@code null}
     */
    @NotNull
    public <V> Optional<V> as(@NotNull final Kind<V> wanted) {
        return Objects.requireNonNull(wanted, "wanted").equals(this.kind)
                ? Optional.of(wanted.type.cast(this.value)) : Optional.empty();
    }

    /**
     * Compares kind and value.
     *
     * @param other the other object
     * @return {@code true} if both say the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final SceneChange that && this.kind.equals(that.kind)
                && this.value.equals(that.value);
    }

    /**
     * Returns a hash code matching {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.kind, this.value);
    }

    /**
     * Returns kind and value, for messages and logs.
     *
     * @return a short text
     */
    @NotNull
    @Override
    public String toString() {
        return this.kind + " " + this.value;
    }

    /**
     * A kind of change and the type of its value.
     *
     * <p>Instances are immutable and thread-safe, and compared by identity.
     *
     * @param <V> the value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Kind<V> {

        /**
         * The name.
         */
        @NotNull
        private final String name;

        /**
         * The value type.
         */
        @NotNull
        private final Class<V> type;

        /**
         * Creates a kind.
         *
         * @param name the name
         * @param type the value type
         */
        private Kind(@NotNull final String name, @NotNull final Class<V> type) {
            this.name = name;
            this.type = type;
        }

        /**
         * Returns the name.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String toString() {
            return this.name;
        }
    }

    /**
     * Where somebody stands.
     *
     * @param who    the id of the cast member
     * @param at     the spot
     * @param facing which way they look, or empty if that did not change
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Placed(@NotNull String who, @NotNull Spot at, @NotNull Optional<Facing> facing) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Placed {
            Objects.requireNonNull(who, "who");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(facing, "facing");
        }
    }

    /**
     * Where somebody looks: in a direction, or at a spot.
     *
     * @param who    the id of the cast member
     * @param facing the direction, or empty if they look at a spot
     * @param toward the spot, or empty if they look in a direction
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Turned(@NotNull String who, @NotNull Optional<Facing> facing, @NotNull Optional<Spot> toward) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Turned {
            Objects.requireNonNull(who, "who");
            Objects.requireNonNull(facing, "facing");
            Objects.requireNonNull(toward, "toward");
        }
    }
}
