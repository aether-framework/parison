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

package de.splatgames.parison.server.content.live.service;

import de.splatgames.parison.server.content.live.service.access.LiveAgent;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The words of the live channel's protocol: its name and version, the close codes, and the JSON helpers the hub
 * builds and reads its messages with.
 *
 * <p>Every message is one JSON object in a text frame, with its type in the field {@code t}. The protocol is named by
 * the WebSocket subprotocol {@value #SUBPROTOCOL}; a later, incompatible version gets a new name, so an old client and
 * a new server never misread each other.
 *
 * <p>The class only holds constants and functions and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveProtocol {

    /**
     * The WebSocket subprotocol a client must ask for.
     */
    @NotNull
    public static final String SUBPROTOCOL = "parison.live.1";

    /**
     * The reason of an operation the server cannot take or answer for now only: sent again under its id, it is taken,
     * or answered as a repeat if it had landed after all.
     */
    @NotNull
    public static final String BUSY = "busy";

    /**
     * The protocol version the welcome message names.
     */
    public static final int VERSION = 1;

    /**
     * Close code: the connection ended normally.
     */
    public static final int NORMAL = 1000;

    /**
     * Close code: the server stops.
     */
    public static final int GOING_AWAY = 1001;

    /**
     * Close code: a message was larger than allowed.
     */
    public static final int TOO_BIG = 1009;

    /**
     * Close code: a message was not a valid message of the protocol.
     */
    public static final int BAD_MESSAGE = 4400;

    /**
     * Close code: the session ended, the account was disabled, or the person has to agree to a legal document first;
     * the client should not reconnect on its own, and learns which of them it is from
     * {@code GET /api/v1/live/admission}.
     */
    public static final int SESSION_ENDED = 4401;

    /**
     * Close code: the client sent nothing for longer than the idle timeout.
     */
    public static final int IDLE = 4408;

    /**
     * Close code: the client sent more messages than allowed, or holds too many connections.
     */
    public static final int TOO_MANY = 4429;

    /**
     * Close code: the client did not read its messages fast enough and its queue overflowed.
     */
    public static final int SLOW = 4503;

    /**
     * The form of an operation kind.
     */
    @NotNull
    static final Pattern KIND = Pattern.compile("[a-z][a-z0-9.-]{0,63}");

    /**
     * The form of a client's operation id.
     */
    @NotNull
    static final Pattern CLIENT_ID = Pattern.compile("[A-Za-z0-9_.:-]{1,64}");

    /**
     * Reads and writes the messages.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Prevents instantiation; the class only holds constants and functions.
     */
    private LiveProtocol() {
    }

    /**
     * Starts a message of a type.
     *
     * @param type the type, written to the field {@code t}
     * @return the message, to be filled
     */
    @NotNull
    static ObjectNode message(@NotNull final String type) {
        final ObjectNode message = MAPPER.createObjectNode();
        message.put("t", type);
        return message;
    }

    /**
     * Returns a new, empty JSON object.
     *
     * @return the object
     */
    @NotNull
    static ObjectNode object() {
        return MAPPER.createObjectNode();
    }

    /**
     * Returns a new, empty JSON array.
     *
     * @return the array
     */
    @NotNull
    static ArrayNode array() {
        return MAPPER.createArrayNode();
    }

    /**
     * Writes a tree as compact JSON text.
     *
     * @param tree the tree
     * @return the text
     */
    @NotNull
    static String write(@NotNull final JsonNode tree) {
        return MAPPER.writeValueAsString(tree);
    }

    /**
     * Reads a tree {@link #write} wrote.
     *
     * @param text the text
     * @return the tree
     */
    @NotNull
    static JsonNode read(@NotNull final String text) {
        return MAPPER.readTree(text);
    }

    /**
     * Returns the size of a text in UTF-8 bytes.
     *
     * @param text the text
     * @return the number of bytes
     */
    static int size(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8).length;
    }

    /**
     * Writes a participant as the protocol shows them.
     *
     * <p>{@code id}, {@code username} and {@code displayName} always name the person. When an agent acts for them,
     * {@code participant} holds the agent's connection id, the key clients tell participants apart by, and
     * {@code agent} describes the agent, so a client never mistakes the agent for the person's own second tab and
     * never shows its work as the person's alone.
     *
     * @param person the participant
     * @return {@code {"id", "username", "displayName"}}, with {@code "participant"} and
     *         {@code "agent": {"connectionId", "name", "ownParticipant", "personId", "personName"}} for an agent
     */
    @NotNull
    static ObjectNode person(@NotNull final LivePerson person) {
        final ObjectNode node = MAPPER.createObjectNode();
        node.put("id", person.id().toString());
        node.put("username", person.username());
        node.put("displayName", person.displayName());
        final LiveAgent agent = person.agent();
        if (agent != null) {
            node.put("participant", person.participant().toString());
            final ObjectNode described = node.putObject("agent");
            described.put("connectionId", agent.connectionId().toString());
            described.put("name", agent.name());
            described.put("ownParticipant", agent.ownParticipant());
            described.put("personId", person.id().toString());
            described.put("personName", person.displayName());
        }
        return node;
    }

    /**
     * Reads a message.
     *
     * @param text the text of a frame
     * @return the message, or {@code null} if the text is not a JSON object with a string field {@code t}
     */
    @Nullable
    static ObjectNode parse(@NotNull final String text) {
        final JsonNode tree;
        try {
            tree = MAPPER.readTree(text);
        } catch (final JacksonException exception) {
            return null;
        }
        if (tree instanceof final ObjectNode message && message.path("t").isString()) {
            return message;
        }
        return null;
    }

    /**
     * Reads a UUID field.
     *
     * @param message the message
     * @param field   the field name
     * @return the UUID, or {@code null} if the field is missing or holds no UUID
     */
    @Nullable
    static UUID uuid(@NotNull final JsonNode message, @NotNull final String field) {
        final JsonNode value = message.get(field);
        if (value == null || !value.isString()) {
            return null;
        }
        try {
            return UUID.fromString(Objects.requireNonNull(value.stringValue()));
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * Reads a string field that has to match a pattern.
     *
     * @param message the message
     * @param field   the field name
     * @param pattern the form the value must have
     * @return the value, or {@code null} if the field is missing, no string, or of another form
     */
    @Nullable
    static String text(@NotNull final JsonNode message, @NotNull final String field, @NotNull final Pattern pattern) {
        final JsonNode value = message.get(field);
        if (value == null || !value.isString()) {
            return null;
        }
        final String text = Objects.requireNonNull(value.stringValue());
        return pattern.matcher(text).matches() ? text : null;
    }
}
