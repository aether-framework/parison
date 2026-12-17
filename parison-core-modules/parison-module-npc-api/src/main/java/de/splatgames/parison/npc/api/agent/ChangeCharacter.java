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
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What {@link NpcAgents#CHARACTER_CHANGE} changes on one character or archetype.
 *
 * <p>Every change names what it replaces, exactly as {@link NpcAgents#CHARACTERS_READ} returned it, so a change never
 * lands on a value the agent did not read. Parison applies a call all or nothing: when one change cannot be made,
 * nothing is written and the refusal says why.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id        the id of the character or archetype
 * @param key       a new export key; the old one stays known to games and migrations
 * @param archetype the id of the archetype to inherit from, or an empty text to stop inheriting
 * @param values    the value slots to change
 * @param texts     the name and description texts to change
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ChangeCharacter(
        @ToolField("Id of the character or archetype") @NotNull String id,
        @ToolField(value = "A new export key: lower case letters, digits and underscores", maxLength = 64)
        @NotNull Optional<String> key,
        @ToolField("Id of the archetype to inherit from; an empty text stops inheriting")
        @NotNull Optional<String> archetype,
        @ToolField(value = "The values to change, at most 20", maxItems = 20)
        @NotNull @Unmodifiable List<ValueChange> values,
        @ToolField(value = "The name and description texts to change", maxItems = 2)
        @NotNull @Unmodifiable List<TextChange> texts) {

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ChangeCharacter {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(archetype, "archetype");
        values = List.copyOf(values);
        texts = List.copyOf(texts);
    }

    /**
     * One value slot to set or to give back to the archetype.
     *
     * @param slot     the slot, such as {@code role}
     * @param replaces the own value this change replaces as JSON text, exactly as read; absent when the value is
     *                 inherited or unset
     * @param value    the new value as JSON text; absent gives up the own value, so the archetype's shows again
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ValueChange(
            @ToolField(value = "The slot: role, homes, appearance, portraits, schedule, relations, social or "
                    + "walkSpeed", example = "role") @NotNull String slot,
            @ToolField(value = "The own value this replaces as JSON text, exactly as characters_read returned it; "
                    + "absent when the value is inherited or unset", maxLength = 100_000)
            @NotNull Optional<String> replaces,
            @ToolField(value = "The new value as JSON text; absent gives up the own value so the archetype's shows "
                    + "again", maxLength = 100_000, example = "\"merchant\"")
            @NotNull Optional<String> value) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ValueChange {
            Objects.requireNonNull(slot, "slot");
            Objects.requireNonNull(replaces, "replaces");
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * The name or the description text to set in the table's source language.
     *
     * @param slot     {@code name} or {@code description}
     * @param replaces the text this change replaces, exactly as read; absent when there is none
     * @param text     the new text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TextChange(
            @ToolField(value = "name or description", example = "name") @NotNull String slot,
            @ToolField(value = "The text this replaces, exactly as characters_read returned it; absent when there "
                    + "is none", maxLength = 10_000)
            @NotNull Optional<String> replaces,
            @ToolField(value = "The new text in the table's source language", maxLength = 10_000)
            @NotNull String text) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TextChange {
            Objects.requireNonNull(slot, "slot");
            Objects.requireNonNull(replaces, "replaces");
            Objects.requireNonNull(text, "text");
        }
    }
}
