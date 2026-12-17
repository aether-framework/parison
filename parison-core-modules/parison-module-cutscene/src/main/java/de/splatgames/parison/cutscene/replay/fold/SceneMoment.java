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

package de.splatgames.parison.cutscene.replay.fold;

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.world.api.effect.WorldMoment;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Everything that is true at one moment of a scene.
 *
 * <p>Two moments are equal exactly when nothing in the scene could tell them apart.
 *
 * @param world   the time, the flags, the variables and the facts
 * @param map     the map the scene shows, or empty while it shows none
 * @param people  where everybody of the cast is, by their id in the cast
 * @param camera  what the camera looks at
 * @param sounds  what goes on sounding until it is stopped, by channel
 * @param looks   how people look in a memory, by their id in the cast; the cast's own look counts for the others
 * @param variant which variant of its maps a memory shows
 * @param unsure  the ids of the steps before whose changes nobody knows
 * @param sure    the things a step has changed since the last of those, so that they are known again
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SceneMoment(@NotNull WorldMoment world, @NotNull Optional<DocumentRef> map,
                          @NotNull Map<String, Standing> people, @NotNull CameraView camera,
                          @NotNull Map<String, Sound> sounds, @NotNull Map<String, String> looks,
                          @NotNull VariantValues variant, @NotNull Set<String> unsure,
                          @NotNull Set<Thing> sure) {

    /**
     * Checks and copies the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SceneMoment {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(map, "map");
        people = Collections.unmodifiableMap(new LinkedHashMap<>(people));
        Objects.requireNonNull(camera, "camera");
        sounds = Collections.unmodifiableMap(new LinkedHashMap<>(sounds));
        looks = Collections.unmodifiableMap(new LinkedHashMap<>(looks));
        Objects.requireNonNull(variant, "variant");
        unsure = Collections.unmodifiableSet(new LinkedHashSet<>(unsure));
        sure = Collections.unmodifiableSet(new LinkedHashSet<>(sure));
    }

    /**
     * Returns where somebody is.
     *
     * @param who the id in the cast
     * @return where they are; {@link Standing#AWAY} for an id the cast does not have
     */
    @NotNull
    public Standing person(@NotNull final String who) {
        return this.people.getOrDefault(who, Standing.AWAY);
    }

    /**
     * Returns what is true of one thing.
     *
     * @param thing the thing
     * @return its value, equal exactly when nobody could tell the difference; empty when nothing is known
     */
    @NotNull
    public Optional<Object> value(@NotNull final Thing thing) {
        final String name = thing.name();
        return switch (thing.kind()) {
            case FLAG -> Optional.ofNullable(this.world.situation().flags().get(name));
            case VARIABLE -> this.world.isResolved(name)
                    ? Optional.ofNullable(this.world.situation().variables().get(name)) : Optional.empty();
            case INPUT -> Optional.ofNullable(this.world.situation().inputs().get(name));
            case TIME -> Optional.of(List.of(this.world.time(), this.world.situation().weekday(),
                    this.world.situation().period()));
            case FACT -> this.world.facts().entrySet().stream().filter(fact -> Thing.fact(fact.getKey()).equals(thing))
                    .<Object>map(Map.Entry::getValue).findFirst();
            case PERSON -> Optional.of(person(name));
            case SOUND -> Optional.ofNullable(this.sounds.get(name));
            case CAMERA -> Optional.of(this.camera);
            case MAP -> this.map.map(Object.class::cast);
        };
    }

    /**
     * Returns the moment with another world.
     *
     * @param other the world
     * @return the moment
     */
    @NotNull
    SceneMoment withWorld(@NotNull final WorldMoment other) {
        return new SceneMoment(other, this.map, this.people, this.camera, this.sounds, this.looks, this.variant,
                this.unsure, this.sure);
    }

    /**
     * Returns the moment with another map.
     *
     * @param other the map
     * @return the moment
     */
    @NotNull
    SceneMoment withMap(@NotNull final DocumentRef other) {
        return new SceneMoment(this.world, Optional.of(other), this.people, this.camera, this.sounds, this.looks,
                this.variant, this.unsure, this.sure);
    }

    /**
     * Returns the moment with somebody elsewhere.
     *
     * @param who      the id in the cast
     * @param standing where they are
     * @return the moment
     */
    @NotNull
    SceneMoment withPerson(@NotNull final String who, @NotNull final Standing standing) {
        final Map<String, Standing> others = new LinkedHashMap<>(this.people);
        others.put(who, standing);
        return new SceneMoment(this.world, this.map, others, this.camera, this.sounds, this.looks, this.variant,
                this.unsure, this.sure);
    }

    /**
     * Returns the moment with another picture.
     *
     * @param view what the camera looks at
     * @return the moment
     */
    @NotNull
    SceneMoment withCamera(@NotNull final CameraView view) {
        return new SceneMoment(this.world, this.map, this.people, view, this.sounds, this.looks, this.variant,
                this.unsure, this.sure);
    }

    /**
     * Returns the moment with another sound on a channel.
     *
     * @param channel the channel
     * @param sound   the sound, or empty for silence
     * @return the moment
     */
    @NotNull
    SceneMoment withSound(@NotNull final String channel, @NotNull final Optional<Sound> sound) {
        final Map<String, Sound> others = new LinkedHashMap<>(this.sounds);
        sound.ifPresentOrElse(playing -> others.put(channel, playing), () -> others.remove(channel));
        return new SceneMoment(this.world, this.map, this.people, this.camera, others, this.looks, this.variant,
                this.unsure, this.sure);
    }

    /**
     * Tells whether what is true of a thing is known.
     *
     * @param thing the thing
     * @return whether no step whose changes nobody knows can have changed it since it was last set
     */
    public boolean isSure(@NotNull final Thing thing) {
        return this.unsure.isEmpty() || this.sure.contains(Objects.requireNonNull(thing, "thing"));
    }

    /**
     * Returns the moment after a step whose changes nobody knows.
     *
     * @param step the id of the step
     * @return the moment, in which nothing is sure
     */
    @NotNull
    SceneMoment withUnsure(@NotNull final String step) {
        // The last one is the reason: nothing that was sure after an earlier one is sure after it.
        return withDoubt(Set.of(step), Set.of());
    }

    /**
     * Returns the moment after a thing was set.
     *
     * @param thing the thing
     * @return the moment, in which the thing is sure
     */
    @NotNull
    SceneMoment withSure(@NotNull final Thing thing) {
        if (isSure(thing)) {
            return this;
        }
        final Set<Thing> all = new LinkedHashSet<>(this.sure);
        all.add(thing);
        return withDoubt(this.unsure, all);
    }

    /**
     * Returns the moment in which a thing is known or not.
     *
     * @param thing the thing
     * @param sure  whether it is known; only a moment in which something is unsure can have more of that
     * @return the moment
     */
    @NotNull
    SceneMoment withSure(@NotNull final Thing thing, final boolean sure) {
        if (sure || !this.sure.contains(thing)) {
            return sure ? withSure(thing) : this;
        }
        final Set<Thing> rest = new LinkedHashSet<>(this.sure);
        rest.remove(thing);
        return withDoubt(this.unsure, rest);
    }

    /**
     * Returns the moment with other doubts.
     *
     * @param steps  the steps whose changes nobody knows
     * @param things the things that are known all the same
     * @return the moment
     */
    @NotNull
    SceneMoment withDoubt(@NotNull final Set<String> steps, @NotNull final Set<Thing> things) {
        return new SceneMoment(this.world, this.map, this.people, this.camera, this.sounds, this.looks, this.variant,
                steps, things);
    }

    /**
     * What the camera looks at.
     *
     * @param to   the middle of the picture, never near somebody; empty while it stays with the player
     * @param zoom how close it is, 1 for the usual size
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CameraView(@NotNull Optional<Spot> to, double zoom) {

        /**
         * The picture as the game shows it without a scene.
         */
        @NotNull
        public static final CameraView USUAL = new CameraView(Optional.empty(), 1);

        /**
         * Checks the components.
         *
         * @throws NullPointerException if {@code to} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CameraView {
            Objects.requireNonNull(to, "to");
        }
    }

    /**
     * A sound that goes on until it is stopped.
     *
     * @param file   the sound
     * @param volume how loud, from 0 to 1
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Sound(@NotNull AssetRef file, double volume) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Sound {
            Objects.requireNonNull(file, "file");
        }
    }
}
