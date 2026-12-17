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
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A scene as it is stored.
 *
 * <p>The steps are one flat list. A step that lies in an answer or a memory says so itself
 * ({@link SceneStep#inside()}), and the order inside is the order of the list. The texts people read are not here:
 * Translation keeps them under the scene, each at the slot {@code step.<step id>.<name>}.
 *
 * <p>What this version does not know is kept, as the {@linkplain de.splatgames.parison.cutscene.api.scene package
 * description} says.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Scene {

    /**
     * The known fields.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> FIELDS = Set.of("key", "map", "trigger", "world", "skippable", "depth", "cast",
            "steps");

    /**
     * The codec. It refuses a cast member, a step or an answer whose id is no
     * {@link de.splatgames.parison.npc.api.speech.PartId}, and an id that is there twice; everything else is read, and
     * what cannot be read is kept.
     */
    @NotNull
    public static final Codec<Scene> CODEC = new StoredCodec<>("scene", Scene::write, Scene::read);

    /**
     * What the scene holds.
     */
    @NotNull
    private final Builder values;

    /**
     * Creates a scene.
     *
     * @param values what it holds; not changed afterward
     */
    private Scene(@NotNull final Builder values) {
        this.values = values;
    }

    /**
     * Starts an empty scene that the game starts by its name and that may be skipped.
     *
     * @param key the name exports use
     * @return a builder
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder builder(@NotNull final String key) {
        return new Builder(StoredObject.empty(FIELDS)).key(key);
    }

    /**
     * Starts a changed copy, which keeps everything that is not set anew.
     *
     * @return a builder that holds what this scene holds
     */
    @NotNull
    @Contract("-> new")
    public Builder toBuilder() {
        return new Builder(this.values);
    }

    /**
     * Returns the name exports use.
     *
     * @return the key; blank if none was given yet
     */
    @NotNull
    public String key() {
        return this.values.key;
    }

    /**
     * Returns the map the scene starts on.
     *
     * @return the map, or empty for a scene of lines alone
     */
    @NotNull
    public Optional<DocumentRef> map() {
        return Optional.ofNullable(this.values.map);
    }

    /**
     * Returns what starts the scene.
     *
     * @return the trigger; {@link SceneTrigger#named()} if none was set
     */
    @NotNull
    public SceneTrigger trigger() {
        return this.values.trigger;
    }

    /**
     * Returns what is different in the world while the scene plays.
     *
     * @return the differences; {@link WorldOverride#EMPTY} for a scene in the here and now
     */
    @NotNull
    public WorldOverride world() {
        return this.values.world;
    }

    /**
     * Tells whether the player may skip the scene.
     *
     * @return {@code true} unless somebody forbade it
     */
    public boolean isSkippable() {
        return this.values.skippable;
    }

    /**
     * Returns the map layer figures walk behind.
     *
     * @return the stable id of the layer, or empty if the map says so itself
     */
    @NotNull
    public Optional<String> depth() {
        return Optional.ofNullable(this.values.depth);
    }

    /**
     * Returns who is in the scene.
     *
     * @return the cast in stored order
     */
    @NotNull
    @Unmodifiable
    public List<CastMember> cast() {
        return this.values.cast;
    }

    /**
     * Returns somebody of the cast.
     *
     * @param id the id
     * @return the cast member, or empty if nobody has the id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<CastMember> cast(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.values.cast.stream().filter(member -> member.id().equals(id)).findFirst();
    }

    /**
     * Returns what happens.
     *
     * @return all steps in stored order, also those that lie in others
     */
    @NotNull
    @Unmodifiable
    public List<SceneStep> steps() {
        return this.values.steps;
    }

    /**
     * Returns the stored fields of the scene itself that this version does not know. Its cast, its steps and its
     * trigger name their own.
     *
     * @return their names
     */
    @NotNull
    @Unmodifiable
    public Set<String> unknownFields() {
        return this.values.rest.unknownFields();
    }

    /**
     * Returns the known fields of the scene itself whose stored value this version cannot read. They count as absent
     * and are kept. Its cast and its steps name their own.
     *
     * @return their names
     */
    @NotNull
    @Unmodifiable
    public Set<String> unreadFields() {
        return this.values.rest.unreadFields();
    }

    /**
     * Writes a scene.
     *
     * @param scene the scene
     * @return the JSON
     */
    @NotNull
    private static ObjectNode write(@NotNull final Scene scene) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        if (!scene.key().isEmpty()) {
            node.put("key", scene.key());
        }
        scene.map().ifPresent(map -> node.set("map", StoredObject.encode(DocumentRef.CODEC, map)));
        if (!scene.trigger().equals(SceneTrigger.named())) {
            node.set("trigger", StoredObject.encode(SceneTrigger.CODEC, scene.trigger()));
        }
        if (!scene.world().equals(WorldOverride.EMPTY)) {
            node.set("world", StoredObject.encode(WorldOverride.CODEC, scene.world()));
        }
        if (!scene.isSkippable()) {
            node.put("skippable", false);
        }
        scene.depth().ifPresent(layer -> node.put("depth", layer));
        if (!scene.cast().isEmpty()) {
            node.set("cast", StoredObject.encode(CastMember.CODEC, scene.cast()));
        }
        if (!scene.steps().isEmpty()) {
            node.set("steps", StoredObject.encode(SceneStep.CODEC, scene.steps()));
        }
        return scene.values.rest.write(node);
    }

    /**
     * Reads a scene.
     *
     * @param node the JSON
     * @return the scene
     * @throws IllegalArgumentException if an id is missing, malformed or there twice
     */
    @NotNull
    private static Scene read(@NotNull final JsonNode node) {
        final StoredObject stored = StoredObject.of(node, FIELDS);
        final Builder values = new Builder(stored);
        values.key = Objects.requireNonNullElse(stored.text("key"), "");
        values.map = stored.read("map", DocumentRef.CODEC);
        values.trigger = Objects.requireNonNullElseGet(stored.take("trigger", SceneTrigger.CODEC),
                SceneTrigger::named);
        values.world = Objects.requireNonNullElse(stored.read("world", WorldOverride.CODEC), WorldOverride.EMPTY);
        values.skippable = stored.flag("skippable", true);
        values.depth = stored.text("depth");
        values.cast = unique("cast members", stored.takeList("cast", CastMember.CODEC), CastMember::id);
        values.steps = unique("steps", stored.takeList("steps", SceneStep.CODEC), SceneStep::id);
        return new Scene(values);
    }

    /**
     * Refuses an id that is there twice.
     *
     * @param <A>    the element type
     * @param what   what the elements are, for the message
     * @param values the elements
     * @param id     returns the id of one
     * @return an unmodifiable copy
     * @throws NullPointerException     if the list or an element is {@code null}
     * @throws IllegalArgumentException if two have the same id
     */
    @NotNull
    @Unmodifiable
    private static <A> List<A> unique(@NotNull final String what, @NotNull final List<A> values,
                                      @NotNull final Function<A, String> id) {
        final Set<String> ids = new HashSet<>();
        for (final A value : values) {
            if (!ids.add(id.apply(value))) {
                throw new IllegalArgumentException("Two " + what + " have the id \"" + id.apply(value) + "\"");
            }
        }
        return List.copyOf(values);
    }

    /**
     * Compares everything that is stored.
     *
     * @param other the other object
     * @return {@code true} if both say the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final Scene that && write(this).equals(write(that));
    }

    /**
     * Returns a hash code matching {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.key(), this.isSkippable(), this.cast().size(), this.steps().size());
    }

    /**
     * Returns the key and the size, for messages and logs.
     *
     * @return a short text
     */
    @NotNull
    @Override
    public String toString() {
        return "Scene[" + this.key() + ", " + this.cast().size() + " in the cast, " + this.steps().size()
                + " steps]";
    }

    /**
     * Builds a scene.
     *
     * <p>A builder belongs to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * The name exports use.
         */
        @NotNull
        private String key = "";

        /**
         * The map, or {@code null}.
         */
        @Nullable
        private DocumentRef map;

        /**
         * What starts the scene.
         */
        @NotNull
        private SceneTrigger trigger = SceneTrigger.named();

        /**
         * What is different in the world.
         */
        @NotNull
        private WorldOverride world = WorldOverride.EMPTY;

        /**
         * Whether the player may skip the scene.
         */
        private boolean skippable = true;

        /**
         * The map layer figures walk behind, or {@code null}.
         */
        @Nullable
        private String depth;

        /**
         * Who is in the scene.
         */
        @NotNull
        @Unmodifiable
        private List<CastMember> cast = List.of();

        /**
         * What happens.
         */
        @NotNull
        @Unmodifiable
        private List<SceneStep> steps = List.of();

        /**
         * What else was stored.
         */
        @NotNull
        private StoredObject rest;

        /**
         * Creates a builder.
         *
         * @param rest what else was stored
         */
        private Builder(@NotNull final StoredObject rest) {
            this.rest = rest;
        }

        /**
         * Creates a copy.
         *
         * @param other the other builder
         */
        private Builder(@NotNull final Builder other) {
            this(other.rest);
            this.key = other.key;
            this.map = other.map;
            this.trigger = other.trigger;
            this.world = other.world;
            this.skippable = other.skippable;
            this.depth = other.depth;
            this.cast = other.cast;
            this.steps = other.steps;
        }

        /**
         * Sets the name exports use.
         *
         * @param name the key
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder key(@NotNull final String name) {
            this.key = Objects.requireNonNull(name, "name");
            this.rest = this.rest.without("key");
            return this;
        }

        /**
         * Sets the map the scene starts on.
         *
         * @param place the map, or {@code null} for a scene of lines alone
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder map(@Nullable final DocumentRef place) {
            this.map = place;
            this.rest = this.rest.without("map");
            return this;
        }

        /**
         * Sets what starts the scene.
         *
         * @param starts the trigger
         * @return this builder
         * @throws NullPointerException if {@code starts} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder trigger(@NotNull final SceneTrigger starts) {
            this.trigger = Objects.requireNonNull(starts, "starts");
            this.rest = this.rest.without("trigger");
            return this;
        }

        /**
         * Sets what is different in the world while the scene plays.
         *
         * @param differences the differences; {@link WorldOverride#EMPTY} for none
         * @return this builder
         * @throws NullPointerException if {@code differences} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder world(@NotNull final WorldOverride differences) {
            this.world = Objects.requireNonNull(differences, "differences");
            this.rest = this.rest.without("world");
            return this;
        }

        /**
         * Sets whether the player may skip the scene.
         *
         * @param allowed whether they may
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder skippable(final boolean allowed) {
            this.skippable = allowed;
            this.rest = this.rest.without("skippable");
            return this;
        }

        /**
         * Sets the map layer figures walk behind.
         *
         * @param layer the stable id of the layer, or {@code null} if the map says so itself
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder depth(@Nullable final String layer) {
            this.depth = layer;
            this.rest = this.rest.without("depth");
            return this;
        }

        /**
         * Sets who is in the scene.
         *
         * @param members the cast
         * @return this builder
         * @throws NullPointerException     if the list or a member is {@code null}
         * @throws IllegalArgumentException if two have the same id
         */
        @NotNull
        @Contract("_ -> this")
        public Builder cast(@NotNull final List<CastMember> members) {
            this.cast = unique("cast members", members, CastMember::id);
            this.rest = this.rest.without("cast");
            return this;
        }

        /**
         * Sets what happens.
         *
         * @param happens all steps, also those that lie in others
         * @return this builder
         * @throws NullPointerException     if the list or a step is {@code null}
         * @throws IllegalArgumentException if two have the same id
         */
        @NotNull
        @Contract("_ -> this")
        public Builder steps(@NotNull final List<SceneStep> happens) {
            this.steps = unique("steps", happens, SceneStep::id);
            this.rest = this.rest.without("steps");
            return this;
        }

        /**
         * Returns the scene.
         *
         * @return the scene
         */
        @NotNull
        @Contract("-> new")
        public Scene build() {
            return new Scene(new Builder(this));
        }
    }
}
