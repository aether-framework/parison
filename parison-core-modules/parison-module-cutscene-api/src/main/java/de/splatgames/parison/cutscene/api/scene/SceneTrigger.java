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
import de.splatgames.parison.world.api.condition.Condition;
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
 * What starts a scene, under which condition, and whether only once.
 *
 * <p>Later versions add kinds. A trigger of a kind this version does not know is kept, and {@link #kind()} names it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneTrigger {

    /**
     * The kind of {@link #enter(Spot)}.
     */
    @NotNull
    public static final String ENTER = "enter";

    /**
     * The kind of {@link #arrive()}.
     */
    @NotNull
    public static final String ARRIVE = "arrive";

    /**
     * The kind of {@link #talk(String)}.
     */
    @NotNull
    public static final String TALK = "talk";

    /**
     * The kind of {@link #after(DocumentRef)}.
     */
    @NotNull
    public static final String AFTER = "after";

    /**
     * The kind of {@link #named()}.
     */
    @NotNull
    public static final String NAMED = "named";

    /**
     * The known fields.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> FIELDS = Set.of("kind", "place", "who", "scene", "when", "once");

    /**
     * The codec: {@code {"kind": "enter", "place": ..., "when": ..., "once": true}}; {@code talk} has {@code "who"}
     * and {@code after} has {@code "scene"} instead of a place.
     */
    @NotNull
    public static final Codec<SceneTrigger> CODEC = new StoredCodec<>("trigger", SceneTrigger::write,
            SceneTrigger::read);

    /**
     * The kind.
     */
    @NotNull
    private final String kind;

    /**
     * The place, or {@code null}.
     */
    @Nullable
    private final Spot place;

    /**
     * The id of the cast member, or {@code null}.
     */
    @Nullable
    private final String who;

    /**
     * The other scene, or {@code null}.
     */
    @Nullable
    private final DocumentRef scene;

    /**
     * The condition.
     */
    @NotNull
    private final Condition when;

    /**
     * Whether the scene plays only once.
     */
    private final boolean once;

    /**
     * What else was stored.
     */
    @NotNull
    private final StoredObject rest;

    /**
     * Creates a trigger.
     *
     * @param kind  the kind
     * @param place the place, or {@code null}
     * @param who   the cast member, or {@code null}
     * @param scene the other scene, or {@code null}
     * @param when  the condition
     * @param once  whether only once
     * @param rest  what else was stored
     */
    private SceneTrigger(@NotNull final String kind, @Nullable final Spot place, @Nullable final String who,
                         @Nullable final DocumentRef scene, @NotNull final Condition when, final boolean once,
                         @NotNull final StoredObject rest) {
        this.kind = kind;
        this.place = place;
        this.who = who;
        this.scene = scene;
        this.when = when;
        this.once = once;
        this.rest = rest;
    }

    /**
     * Returns a trigger that was not read, without a condition.
     *
     * @param kind  the kind
     * @param place the place, or {@code null}
     * @param who   the cast member, or {@code null}
     * @param scene the other scene, or {@code null}
     * @return the trigger
     */
    @NotNull
    private static SceneTrigger of(@NotNull final String kind, @Nullable final Spot place, @Nullable final String who,
                                   @Nullable final DocumentRef scene) {
        return new SceneTrigger(kind, place, who, scene, Condition.ALWAYS, false, StoredObject.empty(FIELDS));
    }

    /**
     * Returns the trigger "the player enters a place or an area".
     *
     * @param place the place
     * @return the trigger
     * @throws NullPointerException if {@code place} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static SceneTrigger enter(@NotNull final Spot place) {
        return of(ENTER, Objects.requireNonNull(place, "place"), null, null);
    }

    /**
     * Returns the trigger "the player arrives on the scene's map".
     *
     * @return the trigger
     */
    @NotNull
    @Contract("-> new")
    public static SceneTrigger arrive() {
        return of(ARRIVE, null, null, null);
    }

    /**
     * Returns the trigger "the player talks to somebody".
     *
     * @param who the id of the cast member
     * @return the trigger
     * @throws NullPointerException if {@code who} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static SceneTrigger talk(@NotNull final String who) {
        return of(TALK, null, Objects.requireNonNull(who, "who"), null);
    }

    /**
     * Returns the trigger "another scene has ended".
     *
     * @param scene the other scene
     * @return the trigger
     * @throws NullPointerException if {@code scene} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static SceneTrigger after(@NotNull final DocumentRef scene) {
        return of(AFTER, null, null, Objects.requireNonNull(scene, "scene"));
    }

    /**
     * Returns the trigger "the game starts the scene by its name".
     *
     * @return the trigger
     */
    @NotNull
    @Contract("-> new")
    public static SceneTrigger named() {
        return of(NAMED, null, null, null);
    }

    /**
     * Returns this trigger under a condition.
     *
     * @param condition the condition; {@link Condition#ALWAYS} for none
     * @return the copy
     * @throws NullPointerException if {@code condition} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public SceneTrigger when(@NotNull final Condition condition) {
        return new SceneTrigger(this.kind, this.place, this.who, this.scene,
                Objects.requireNonNull(condition, "condition"), this.once, this.rest.without("when"));
    }

    /**
     * Returns this trigger, good for one time only or for every time.
     *
     * @param onlyOnce whether the scene plays only once
     * @return the copy
     */
    @NotNull
    @Contract("_ -> new")
    public SceneTrigger once(final boolean onlyOnce) {
        return new SceneTrigger(this.kind, this.place, this.who, this.scene, this.when, onlyOnce,
                this.rest.without("once"));
    }

    /**
     * Returns the kind.
     *
     * @return the name, such as {@link #ENTER}; also one this version does not know
     */
    @NotNull
    public String kind() {
        return this.kind;
    }

    /**
     * Returns the place that is entered.
     *
     * @return the place of {@link #ENTER}, empty for other kinds
     */
    @NotNull
    public Optional<Spot> place() {
        return Optional.ofNullable(this.place);
    }

    /**
     * Returns who is talked to.
     *
     * @return the id of the cast member of {@link #TALK}, empty for other kinds
     */
    @NotNull
    public Optional<String> who() {
        return Optional.ofNullable(this.who);
    }

    /**
     * Returns the scene that ends before this one.
     *
     * @return the scene of {@link #AFTER}, empty for other kinds
     */
    @NotNull
    public Optional<DocumentRef> scene() {
        return Optional.ofNullable(this.scene);
    }

    /**
     * Returns the condition.
     *
     * @return the condition; {@link Condition#ALWAYS} for none
     */
    @NotNull
    public Condition when() {
        return this.when;
    }

    /**
     * Tells whether the scene plays only once.
     *
     * @return {@code true} if it does not start a second time
     */
    public boolean isOnce() {
        return this.once;
    }

    /**
     * Returns the stored fields this version does not know.
     *
     * @return their names
     */
    @NotNull
    @Unmodifiable
    public Set<String> unknownFields() {
        return this.rest.unknownFields();
    }

    /**
     * Writes a trigger.
     *
     * @param trigger the trigger
     * @return the JSON
     */
    @NotNull
    private static ObjectNode write(@NotNull final SceneTrigger trigger) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("kind", trigger.kind);
        trigger.place().ifPresent(spot -> node.set("place", StoredObject.encode(Spot.CODEC, spot)));
        trigger.who().ifPresent(member -> node.put("who", member));
        trigger.scene().ifPresent(other -> node.set("scene", StoredObject.encode(DocumentRef.CODEC, other)));
        if (!trigger.when.equals(Condition.ALWAYS)) {
            node.set("when", StoredObject.encode(Condition.CODEC, trigger.when));
        }
        if (trigger.once) {
            node.put("once", true);
        }
        return trigger.rest.write(node);
    }

    /**
     * Reads a trigger.
     *
     * @param node the JSON
     * @return the trigger
     * @throws IllegalArgumentException if a field is malformed or the kind is missing
     */
    @NotNull
    private static SceneTrigger read(@NotNull final JsonNode node) {
        final StoredObject stored = StoredObject.of(node, FIELDS);
        final String kind = stored.text("kind");
        if (kind == null) {
            throw new IllegalArgumentException("\"kind\" is missing");
        }
        final SceneTrigger trigger = new SceneTrigger(kind, stored.take("place", Spot.CODEC), stored.text("who"),
                stored.read("scene", DocumentRef.CODEC),
                Objects.requireNonNullElse(stored.read("when", Condition.CODEC), Condition.ALWAYS),
                stored.flag("once", false), stored);
        stored.requireReadable();
        return trigger;
    }

    /**
     * Compares everything that is stored.
     *
     * @param other the other object
     * @return {@code true} if both say the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final SceneTrigger that && write(this).equals(write(that));
    }

    /**
     * Returns a hash code matching {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.kind, this.who, this.once);
    }

    /**
     * Returns the stored form, for messages and logs.
     *
     * @return the JSON
     */
    @NotNull
    @Override
    public String toString() {
        return write(this).toString();
    }
}
