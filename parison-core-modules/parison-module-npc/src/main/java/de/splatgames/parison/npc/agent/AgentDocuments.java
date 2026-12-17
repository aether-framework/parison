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


package de.splatgames.parison.npc.agent;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.inherit.Slot;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the agent tools share: finding a character or an archetype among the documents the caller sees, and turning
 * stored content into JSON text and back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AgentDocuments {

    /**
     * Reads JSON text an agent sends.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private AgentDocuments() {
    }

    /**
     * Returns the characters and the archetypes the caller sees, characters first.
     *
     * @param documents the documents the caller sees
     * @return the documents
     */
    @NotNull
    @Unmodifiable
    static List<ProjectDocument<CharacterContent>> all(@NotNull final ProjectDocuments documents) {
        final List<ProjectDocument<CharacterContent>> all = new ArrayList<>(documents.documents(NpcApi.CHARACTER));
        all.addAll(documents.documents(NpcApi.ARCHETYPE));
        return List.copyOf(all);
    }

    /**
     * Finds a character or an archetype the caller sees.
     *
     * @param documents the documents the caller sees
     * @param id        the document's id
     * @return the document, or empty
     */
    @NotNull
    static Optional<ProjectDocument<CharacterContent>> find(@NotNull final ProjectDocuments documents,
                                                            @NotNull final String id) {
        return all(documents).stream().filter(document -> document.id().equals(id)).findFirst();
    }

    /**
     * Returns the name of a document the caller sees, quoted, or its id when the caller does not see it.
     *
     * @param documents the documents the caller sees
     * @param id        the document's id
     * @return the quoted name, or the id
     */
    @NotNull
    static String named(@NotNull final ProjectDocuments documents, @NotNull final String id) {
        return find(documents, id).map(document -> "\"" + document.name() + "\"").orElse(id);
    }

    /**
     * Encodes content in its stored form.
     *
     * @param content the content
     * @return the stored JSON
     */
    @NotNull
    static JsonNode encode(@NotNull final CharacterContent content) {
        return CharacterContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, content)
                .getOrThrow(IllegalStateException::new);
    }

    /**
     * Decodes content in its stored form.
     *
     * @param json the stored JSON
     * @param why  receives the reason when the JSON is not valid
     * @return the content, or {@code null} with the reason in {@code why} when it is not valid
     */
    @Nullable
    static CharacterContent decode(@NotNull final JsonNode json, @NotNull final List<String> why) {
        try {
            final var parsed = CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE, json);
            if (parsed.isError()) {
                why.add(parsed.error().orElse("the value is not valid"));
                return null;
            }
            return parsed.result().orElseThrow();
        } catch (final RuntimeException failure) {
            why.add(String.valueOf(failure.getMessage()));
            return null;
        }
    }

    /**
     * Returns content with other values.
     *
     * @param content the content
     * @param values  the values
     * @return the content with the values
     */
    @NotNull
    static CharacterContent withValues(@NotNull final CharacterContent content, @NotNull final CharacterValues values) {
        return new CharacterContent(content.key(), content.formerKeys(), content.inherits(), values, content.aspects(),
                content.fields(), content.instanceLimit());
    }

    /**
     * Returns a slot's value in stored JSON.
     *
     * @param content the content
     * @param slot    the slot
     * @return the value, or empty when the content does not set it
     */
    @NotNull
    static Optional<JsonNode> value(@NotNull final CharacterContent content, @NotNull final Slot slot) {
        final JsonNode value = encode(content).path("values").get(slot.key());
        return value == null || value.isNull() ? Optional.empty() : Optional.of(value);
    }

    /**
     * Finds a slot by its key.
     *
     * @param key the key, such as {@code role}
     * @return the slot, or empty
     */
    @NotNull
    static Optional<Slot> slot(@NotNull final String key) {
        for (final Slot slot : Slot.values()) {
            if (slot.key().equals(key)) {
                return Optional.of(slot);
            }
        }
        return Optional.empty();
    }

    /**
     * Tells whether a slot holds a text that lives in a Translation row.
     *
     * @param slot the slot
     * @return whether it is the name or the description
     */
    static boolean text(@NotNull final Slot slot) {
        return slot == Slot.NAME || slot == Slot.DESCRIPTION;
    }

    /**
     * Reads JSON text an agent sent.
     *
     * @param text what the agent sent
     * @param what what the text is, for the refusal
     * @return the JSON
     * @throws ToolFailure if the text is no JSON
     */
    @NotNull
    static JsonNode parse(@NotNull final String text, @NotNull final String what) throws ToolFailure {
        try {
            return JSON.readTree(text);
        } catch (final JacksonException failure) {
            throw new ToolFailure("Nothing was written: " + what + " is no JSON text: " + failure.getOriginalMessage());
        }
    }
}
