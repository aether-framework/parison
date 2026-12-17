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
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.npc.api.speech.Participant;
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
 * Somebody in a scene: who it is, where they are at the start, how they look, and what becomes of them afterward.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CastMember {

    /**
     * The known fields.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> FIELDS = Set.of("id", "who", "from", "look", "after");

    /**
     * The codec: the form of a {@link Participant} with {@code "from"}, {@code "look"} and {@code "after"} beside it.
     * It refuses only an id that is missing or malformed.
     */
    @NotNull
    public static final Codec<CastMember> CODEC = new StoredCodec<>("cast member", CastMember::write,
            CastMember::read);

    /**
     * The id.
     */
    @NotNull
    private final String id;

    /**
     * Who it is, or {@code null} if that could not be read.
     */
    @Nullable
    private final Participant participant;

    /**
     * Where they are at the start, or {@code null} if they are not there yet.
     */
    @Nullable
    private final CastStart from;

    /**
     * The look, or {@code null} for the usual one.
     */
    @Nullable
    private final String look;

    /**
     * Whether they go back to their day afterward.
     */
    private final boolean goesBack;

    /**
     * What else was stored.
     */
    @NotNull
    private final StoredObject rest;

    /**
     * Creates a cast member.
     *
     * @param id          the id
     * @param participant who it is, or {@code null}
     * @param from        where they are at the start, or {@code null}
     * @param look        the look, or {@code null}
     * @param goesBack    whether they go back to their day afterward
     * @param rest        what else was stored
     */
    private CastMember(@NotNull final String id, @Nullable final Participant participant,
                       @Nullable final CastStart from, @Nullable final String look, final boolean goesBack,
                       @NotNull final StoredObject rest) {
        this.id = id;
        this.participant = participant;
        this.from = from;
        this.look = look;
        this.goesBack = goesBack;
        this.rest = rest;
    }

    /**
     * Returns a cast member who is not there at the start, has their usual look and stays where the scene leaves
     * them.
     *
     * @param participant who it is
     * @return the cast member, with the participant's id
     * @throws NullPointerException if {@code participant} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static CastMember of(@NotNull final Participant participant) {
        return new CastMember(Objects.requireNonNull(participant, "participant").id(), participant, null, null, false,
                StoredObject.empty(FIELDS));
    }

    /**
     * Returns this cast member with another start.
     *
     * @param start where they are when the scene starts, or {@code null} if they are not there yet
     * @return the copy
     */
    @NotNull
    @Contract("_ -> new")
    public CastMember from(@Nullable final CastStart start) {
        return new CastMember(this.id, this.participant, start, this.look, this.goesBack, this.rest.without("from"));
    }

    /**
     * Returns this cast member with another look.
     *
     * @param variant the id of a look of the character, or {@code null} for the usual one
     * @return the copy
     */
    @NotNull
    @Contract("_ -> new")
    public CastMember look(@Nullable final String variant) {
        return new CastMember(this.id, this.participant, this.from, variant, this.goesBack,
                this.rest.without("look"));
    }

    /**
     * Returns this cast member, going back to their day after the scene or staying where it leaves them.
     *
     * @param back whether they go back
     * @return the copy
     */
    @NotNull
    @Contract("_ -> new")
    public CastMember goesBack(final boolean back) {
        return new CastMember(this.id, this.participant, this.from, this.look, back, this.rest.without("after"));
    }

    /**
     * Returns the id, by which the steps of the scene name them.
     *
     * @return the id
     */
    @NotNull
    public String id() {
        return this.id;
    }

    /**
     * Returns who it is.
     *
     * @return the character, the player or an extra; empty if it could not be read
     */
    @NotNull
    public Optional<Participant> participant() {
        return Optional.ofNullable(this.participant);
    }

    /**
     * Returns where they are when the scene starts.
     *
     * @return the start, or empty if they are not there yet
     */
    @NotNull
    public Optional<CastStart> from() {
        return Optional.ofNullable(this.from);
    }

    /**
     * Returns the look they have in the scene.
     *
     * @return the id of a look of the character, or empty for the usual one
     */
    @NotNull
    public Optional<String> look() {
        return Optional.ofNullable(this.look);
    }

    /**
     * Tells whether they go back to their day after the scene.
     *
     * @return {@code false} if they stay where the scene leaves them
     */
    public boolean goesBack() {
        return this.goesBack;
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
     * Returns the known fields whose stored value this version cannot read. They count as absent and are kept.
     *
     * @return their names
     */
    @NotNull
    @Unmodifiable
    public Set<String> unreadFields() {
        return this.rest.unreadFields();
    }

    /**
     * Writes a cast member.
     *
     * @param member the cast member
     * @return the JSON
     */
    @NotNull
    private static ObjectNode write(@NotNull final CastMember member) {
        final ObjectNode node = member.participant == null
                ? JsonNodeFactory.instance.objectNode().put("id", member.id)
                : (ObjectNode) StoredObject.encode(Participant.CODEC, member.participant);
        member.from().ifPresent(start -> node.set("from", StoredObject.encode(CastStart.CODEC, start)));
        member.look().ifPresent(variant -> node.put("look", variant));
        if (member.goesBack) {
            node.put("after", "back");
        }
        return member.rest.write(node);
    }

    /**
     * Reads a cast member.
     *
     * @param node the JSON
     * @return the cast member
     * @throws IllegalArgumentException if the id is missing or malformed
     */
    @NotNull
    private static CastMember read(@NotNull final JsonNode node) {
        final StoredObject stored = StoredObject.of(node, FIELDS);
        final String id = stored.id("a cast member");
        // A participant keeps every field beside its own, so it sees only its own: the others are written here.
        final Participant participant = stored.read("who", who -> participant(id, who));
        final String after = stored.word("after", Set.of("stays", "back"));
        return new CastMember(id, participant, stored.take("from", CastStart.CODEC), stored.text("look"),
                "back".equals(after), stored);
    }

    /**
     * Reads who it is.
     *
     * @param id  the id
     * @param who the JSON of the field
     * @return the participant
     * @throws IllegalArgumentException if it is malformed
     */
    @NotNull
    private static Participant participant(@NotNull final String id, @NotNull final JsonNode who) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode().put("id", id);
        node.set("who", who);
        return Participant.CODEC.parse(JsonNodeOps.INSTANCE, node).getOrThrow(IllegalArgumentException::new);
    }

    /**
     * Compares everything that is stored.
     *
     * @param other the other object
     * @return {@code true} if both say the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final CastMember that && write(this).equals(write(that));
    }

    /**
     * Returns a hash code matching {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.id, this.look, this.goesBack);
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
