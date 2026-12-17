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

package de.splatgames.parison.npc.api.speech;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.translation.api.speaker.Speaker;
import java.util.LinkedHashSet;
import java.util.Map;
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
 * Someone who takes part in a scene or a conversation: a character, the player, or somebody without a character of
 * their own, such as a voice behind a door.
 *
 * <p>Lines name a participant by its {@link #id()}, so a line stays with its speaker when another character takes the
 * part. Later versions may add kinds of participants, so a reader always has an answer for one that is none of the
 * three:
 *
 * {@snippet lang=java id=nameOfAParticipant :
 * @NotNull
 * public static String nameOf(@NotNull final Participant participant,
 *                             @NotNull final Function<CharacterRef, String> characters) {
 *     return participant.isPlayer() ? "The player"
 *             : participant.character().map(characters).or(participant::extra).orElse("Somebody");
 * }
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Line#speaker()
 */
public final class Participant {

    /**
     * The codec: {@code {"id": "mira", "who": {"character": {"document": ...}}}}, where {@code who} is
     * {@code {"player": true}} for the player and {@code {"extra": "A voice"}} for somebody without a character. The
     * character counts as a reference of the document that holds the participant.
     */
    @NotNull
    public static final Codec<Participant> CODEC = new SpeechJson.Form<>("participant", Participant::write,
            Participant::read);

    /**
     * The fields of {@code who} this version knows.
     */
    @NotNull
    private static final Set<String> KINDS = Set.of("character", "player", "extra");

    /**
     * The id lines name.
     */
    @NotNull
    private final String id;

    /**
     * The character, or {@code null} if it is none.
     */
    @Nullable
    private final CharacterRef character;

    /**
     * Whether it is the player.
     */
    private final boolean player;

    /**
     * The name of somebody without a character, or {@code null} if it is none of these.
     */
    @Nullable
    private final String extra;

    /**
     * The fields of {@code who} this version does not know.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, JsonNode> unknownWho;

    /**
     * The fields beside {@code who} this version does not know.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, JsonNode> unknown;

    /**
     * Creates a participant, which is at most one of the three kinds.
     *
     * @param id         the id lines name
     * @param character  the character, or {@code null}
     * @param player     whether it is the player
     * @param extra      the name of somebody without a character, or {@code null}
     * @param unknownWho the fields of {@code who} this version does not know, which the participant owns from here on
     * @param unknown    the other fields this version does not know, which the participant owns from here on
     * @throws NullPointerException     if {@code id} is {@code null}
     * @throws IllegalArgumentException if the id or the name has another form
     */
    private Participant(@NotNull final String id, @Nullable final CharacterRef character, final boolean player,
                        @Nullable final String extra, @NotNull final Map<String, JsonNode> unknownWho,
                        @NotNull final Map<String, JsonNode> unknown) {
        if (extra != null && !Speaker.isValidName(extra)) {
            throw new IllegalArgumentException("A name has 1 to " + Speaker.MAX_NAME_LENGTH
                    + " characters without control characters, unlike \"" + extra + "\"");
        }
        this.id = PartId.require(id, "a participant");
        this.character = character;
        this.player = player;
        this.extra = extra;
        this.unknownWho = unknownWho;
        this.unknown = unknown;
    }

    /**
     * Creates a participant who is a character.
     *
     * @param id        the id lines name, in the form of a {@link PartId}; a new one comes from
     *                  {@link de.splatgames.parison.module.api.StableIds}
     * @param character the character
     * @return the participant
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the id has another form
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Participant character(@NotNull final String id, @NotNull final CharacterRef character) {
        return new Participant(id, Objects.requireNonNull(character, "character"), false, null, Map.of(), Map.of());
    }

    /**
     * Creates the participant who is the player.
     *
     * @param id the id lines name, of the form {@link #character(String, CharacterRef)} describes
     * @return the participant
     * @throws NullPointerException     if {@code id} is {@code null}
     * @throws IllegalArgumentException if the id has another form
     */
    @NotNull
    @Contract("_ -> new")
    public static Participant player(@NotNull final String id) {
        return new Participant(id, null, true, null, Map.of(), Map.of());
    }

    /**
     * Creates a participant without a character, such as a voice or a passer-by.
     *
     * @param id   the id lines name, of the form {@link #character(String, CharacterRef)} describes
     * @param name what writers and translators call them, 1 to {@value Speaker#MAX_NAME_LENGTH} characters without
     *             control characters; a name the player reads is a text of its own
     * @return the participant
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the id or the name has another form
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Participant extra(@NotNull final String id, @NotNull final String name) {
        return new Participant(id, null, false, Objects.requireNonNull(name, "name"), Map.of(), Map.of());
    }

    /**
     * Returns the id lines name.
     *
     * @return the id, unique among those who take part together
     */
    @NotNull
    public String id() {
        return this.id;
    }

    /**
     * Returns the character.
     *
     * @return the character, or empty if the participant is none
     */
    @NotNull
    public Optional<CharacterRef> character() {
        return Optional.ofNullable(this.character);
    }

    /**
     * Tells whether the participant is the player.
     *
     * @return {@code true} for the player
     */
    public boolean isPlayer() {
        return this.player;
    }

    /**
     * Returns what somebody without a character is called.
     *
     * @return the name for writers and translators, or empty if the participant is the player or a character
     */
    @NotNull
    public Optional<String> extra() {
        return Optional.ofNullable(this.extra);
    }

    /**
     * Tells whether this version knows who it is.
     *
     * @return {@code false} for a kind of participant a later version added, so that whoever plays it says so
     */
    public boolean isKnown() {
        return this.player || this.character != null || this.extra != null;
    }

    /**
     * Returns the names of the fields this version does not know and only keeps.
     *
     * @return the names, those inside {@code who} as {@code who.<name>}; empty for a participant this
     *         version understands entirely
     */
    @NotNull
    @Unmodifiable
    public Set<String> unknownFields() {
        final Set<String> names = new LinkedHashSet<>();
        this.unknownWho.keySet().forEach(name -> names.add("who." + name));
        names.addAll(this.unknown.keySet());
        return Set.copyOf(names);
    }

    /**
     * Writes a participant.
     *
     * @param participant the participant
     * @return its JSON
     */
    @NotNull
    private static JsonNode write(@NotNull final Participant participant) {
        // The character's codec writes {"character": {...}}, which is the form of who.
        final ObjectNode who = participant.character == null ? JsonNodeFactory.instance.objectNode()
                : (ObjectNode) SpeechJson.encode(CharacterRef.CODEC, participant.character);
        if (participant.player) {
            who.put("player", true);
        }
        if (participant.extra != null) {
            who.put("extra", participant.extra);
        }
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("id", participant.id);
        node.set("who", SpeechJson.keep(who, participant.unknownWho));
        return SpeechJson.keep(node, participant.unknown);
    }

    /**
     * Reads a participant.
     *
     * @param node the JSON
     * @return the participant
     * @throws IllegalArgumentException if the JSON is no participant, names nobody or more than one
     */
    @NotNull
    private static Participant read(@NotNull final JsonNode node) {
        final String id = SpeechJson.readId(node, "a participant");
        if (!node.has("who")) {
            throw new IllegalArgumentException("\"who\" is missing");
        }
        final JsonNode who = SpeechJson.object(node.get("who"));
        final long kinds = KINDS.stream().filter(who::has).count();
        if (who.isEmpty() || kinds > 1) {
            throw new IllegalArgumentException("\"who\" is exactly one of character, player and extra");
        }
        if (who.has("player") && !(who.get("player").isBoolean() && who.get("player").booleanValue())) {
            throw new IllegalArgumentException("\"player\" is true or left out");
        }
        return new Participant(id, who.has("character") ? SpeechJson.value(CharacterRef.CODEC, node, "who") : null,
                who.has("player"), SpeechJson.text(who, "extra"), SpeechJson.unknown(who, KINDS),
                SpeechJson.unknown(node, Set.of("id", "who")));
    }

    /**
     * Compares by id, by who it is and by the fields this version does not know.
     *
     * @param other the other object
     * @return {@code true} if both are the same participant
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final Participant that && this.id.equals(that.id) && this.player == that.player
                && Objects.equals(this.character, that.character) && Objects.equals(this.extra, that.extra)
                && this.unknownWho.equals(that.unknownWho) && this.unknown.equals(that.unknown);
    }

    /**
     * Returns the hash code of the participant.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.id, this.character, this.player, this.extra, this.unknownWho, this.unknown);
    }

    /**
     * Returns the participant for messages.
     *
     * @return its JSON
     */
    @NotNull
    @Override
    public String toString() {
        return write(this).toString();
    }
}
