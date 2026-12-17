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


package de.splatgames.parison.npc.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What {@link NpcAgents#CHARACTERS_READ} found: the characters and archetypes the caller may read.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param characters the documents found, at most {@link ReadCharacters#LIMIT}
 * @param more       how many more documents matched than were returned
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FoundCharacters(
        @ToolField("The characters and archetypes found") @NotNull @Unmodifiable List<Found> characters,
        @ToolField("How many more documents matched; narrow the search to see them") int more) {

    /**
     * Validates the components and copies the list.
     *
     * @throws NullPointerException     if a component or a document is {@code null}
     * @throws IllegalArgumentException if {@code more} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FoundCharacters {
        characters = List.copyOf(characters);
        if (more < 0) {
            throw new IllegalArgumentException("more must not be negative: " + more);
        }
    }

    /**
     * One character or archetype with its effective values.
     *
     * @param id        the document's id
     * @param archetype whether the document is an archetype
     * @param name      the document's name in the explorer
     * @param key       the export key games find it by
     * @param inherits  the id of the archetype it inherits from, if any
     * @param broken    why the inheritance chain stops early, if it does
     * @param values    every value slot with its value and where it comes from
     * @param texts     the name and the description texts with the row they live in
     * @param fields    the team field values by field id, as JSON text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Found(
            @ToolField("Id of the document") @NotNull String id,
            @ToolField("true for an archetype, false for a character") boolean archetype,
            @ToolField("Name of the document in the explorer") @NotNull String name,
            @ToolField("Export key games find it by") @NotNull String key,
            @ToolField("Id of the archetype it inherits from") @NotNull Optional<String> inherits,
            @ToolField("Why the inheritance stops early: an archetype that is missing, hidden or in a loop")
            @NotNull Optional<String> broken,
            @ToolField("Every value with where it comes from") @NotNull @Unmodifiable List<Value> values,
            @ToolField("The name and description texts") @NotNull @Unmodifiable List<Text> texts,
            @ToolField("Team field values by field id, as JSON text")
            @NotNull @Unmodifiable Map<String, String> fields) {

        /**
         * Validates the components and copies the collections.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Found {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(inherits, "inherits");
            Objects.requireNonNull(broken, "broken");
            values = List.copyOf(values);
            texts = List.copyOf(texts);
            fields = Map.copyOf(fields);
        }
    }

    /**
     * One value slot.
     *
     * @param slot  the slot, such as {@code role} or {@code schedule}
     * @param from  {@code own}, {@code inherited} or {@code unset}
     * @param owner the id of the archetype an inherited value comes from
     * @param value the effective value as JSON text; absent when unset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Value(
            @ToolField(value = "The slot", example = "role") @NotNull String slot,
            @ToolField(value = "own, inherited or unset", example = "inherited") @NotNull String from,
            @ToolField("Id of the archetype an inherited value comes from") @NotNull Optional<String> owner,
            @ToolField("The effective value as JSON text; pass it as replaces when changing an own value")
            @NotNull Optional<String> value) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Value {
            Objects.requireNonNull(slot, "slot");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * The name or the description text.
     *
     * @param slot   {@code name} or {@code description}
     * @param from   {@code own}, {@code inherited} or {@code unset}
     * @param owner  the id of the archetype an inherited text comes from
     * @param table  the id of the translation table holding the row
     * @param entry  the id of the row
     * @param locale the source language of the table
     * @param text   the source text; absent when unset or when the row is hidden from the caller
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Text(
            @ToolField(value = "name or description", example = "name") @NotNull String slot,
            @ToolField(value = "own, inherited or unset", example = "own") @NotNull String from,
            @ToolField("Id of the archetype an inherited text comes from") @NotNull Optional<String> owner,
            @ToolField("Id of the translation table holding the text") @NotNull Optional<String> table,
            @ToolField("Id of the text's row in that table") @NotNull Optional<String> entry,
            @ToolField("Source language of the table") @NotNull Optional<String> locale,
            @ToolField("The source text; pass it as replaces when changing the text") @NotNull Optional<String> text) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Text {
            Objects.requireNonNull(slot, "slot");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(entry, "entry");
            Objects.requireNonNull(locale, "locale");
            Objects.requireNonNull(text, "text");
        }
    }
}
