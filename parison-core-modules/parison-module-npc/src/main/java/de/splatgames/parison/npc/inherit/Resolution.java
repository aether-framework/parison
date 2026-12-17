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


package de.splatgames.parison.npc.inherit;

import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.character.CharacterValues;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * A character's or an archetype's effective values with everything it inherits resolved, and where each came from.
 *
 * <p>Each origin is the id of the document that holds the value: the resolved document's own id for its own values,
 * an archetype's id for an inherited one. A value no document of the chain has is left out of the origins and empty
 * in {@link #values()}.
 *
 * @param values     the effective values; a slot is empty only if no document of the chain has it
 * @param aspects    the effective aspects, one per type: the own ones in their order, then the inherited ones by the
 *                   chain's order
 * @param fields     the effective team field values by field id
 * @param valueFrom  the document each present value came from
 * @param aspectFrom the document each aspect came from, by payload type id
 * @param fieldFrom  the document each team field value came from, by field id
 * @param chain      the archetypes walked, nearest first, each once; empty without an archetype
 * @param broken     where the chain stopped before its end, if it did
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Resolution(@NotNull CharacterValues values,
                         @NotNull @Unmodifiable List<ContributedPayload> aspects,
                         @NotNull @Unmodifiable Map<String, JsonNode> fields,
                         @NotNull @Unmodifiable Map<Slot, String> valueFrom,
                         @NotNull @Unmodifiable Map<String, String> aspectFrom,
                         @NotNull @Unmodifiable Map<String, String> fieldFrom,
                         @NotNull @Unmodifiable List<String> chain,
                         @NotNull Optional<Break> broken) {

    /**
     * Copies the collections.
     *
     * @param values     the effective values
     * @param aspects    the effective aspects
     * @param fields     the effective team field values
     * @param valueFrom  the document each present value came from
     * @param aspectFrom the document each aspect came from
     * @param fieldFrom  the document each team field value came from
     * @param chain      the archetypes walked
     * @param broken     where the chain stopped, if it did
     * @throws NullPointerException if an argument is {@code null}
     */
    public Resolution {
        Objects.requireNonNull(values, "values");
        aspects = List.copyOf(aspects);
        final Map<String, JsonNode> copy = new LinkedHashMap<>();
        fields.forEach((id, value) -> copy.put(id, value.deepCopy()));
        fields = Collections.unmodifiableMap(copy);
        final Map<Slot, String> origins = new EnumMap<>(Slot.class);
        origins.putAll(valueFrom);
        valueFrom = Collections.unmodifiableMap(origins);
        aspectFrom = Collections.unmodifiableMap(new LinkedHashMap<>(aspectFrom));
        fieldFrom = Collections.unmodifiableMap(new LinkedHashMap<>(fieldFrom));
        chain = List.copyOf(chain);
        Objects.requireNonNull(broken, "broken");
    }

    /**
     * Returns copies of the effective team field values, so a caller cannot change the resolution.
     *
     * @return the team field values by field id
     */
    @NotNull
    @Override
    @Unmodifiable
    public Map<String, JsonNode> fields() {
        final Map<String, JsonNode> copy = new LinkedHashMap<>();
        this.fields.forEach((id, value) -> copy.put(id, value.deepCopy()));
        return Collections.unmodifiableMap(copy);
    }
}
