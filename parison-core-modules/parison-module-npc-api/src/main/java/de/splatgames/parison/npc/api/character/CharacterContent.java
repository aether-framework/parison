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

package de.splatgames.parison.npc.api.character;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.internal.Checks;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * A character or an archetype, the content of a {@code core.npc:character} or {@code core.npc:archetype} document.
 *
 * <p>A character inherits the values it leaves empty from its archetype, which inherits from its own in turn; an
 * archetype is a character that others are made from and that may limit how many are. Modules add their own data to
 * a character as aspects; the project adds its own fields.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key           the key the game reads, a lower-case letter followed by lower-case letters, digits and
 *                      underscores
 * @param formerKeys    keys the character had before, which the game still accepts; distinct and other than
 *                      {@code key}
 * @param inherits      the archetype the character inherits from, or empty for none
 * @param values        the character's own values
 * @param aspects       the data modules add, one per payload type
 * @param fields        the project's own fields by their id, a lower-case letter followed by lower-case letters,
 *                      digits and underscores; the values are copied deeply
 * @param instanceLimit for an archetype, how many characters may be made from it, at least 1; empty for no limit
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record CharacterContent(@NotNull String key,
                               @NotNull @Unmodifiable List<String> formerKeys,
                               @NotNull Optional<ArchetypeRef> inherits,
                               @NotNull CharacterValues values,
                               @NotNull @Unmodifiable List<ContributedPayload> aspects,
                               @NotNull @Unmodifiable Map<String, JsonNode> fields,
                               @NotNull OptionalInt instanceLimit) {

    /**
     * Reads and writes a character or an archetype in its stored form:
     * <pre>{@code
     * {"key": "mira", "formerKeys": ["mira_smith"], "inherits": {"archetype": {"document": "<id>"}},
     *  "values": {"name": {"table": {"document": "<id>"}, "entry": "<id>"}, "role": "shopkeeper"},
     *  "aspects": [{"$payload": "acme.quests:giver", "version": 1, "data": {}}],
     *  "fields": {"age": 31, "voice": {"asset": "<uuid>"}}, "instanceLimit": 3}
     * }</pre>
     * {@code values} holds only the values the character sets itself, in the record form of {@link CharacterValues};
     * {@code inherits} and {@code instanceLimit} are left out when absent. Every pointer in it is a reference a
     * reference search finds: the archetype, the texts, homes, looks, portraits, plans, relations, the aspects'
     * references through their contributors' codecs, and team field values in the form of a document reference or a
     * file. Fields the codec does not know are ignored when reading.
     */
    @NotNull
    public static final Codec<CharacterContent> CODEC = new CharacterJson();

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component, an element, or a key or value of {@code fields} is
     *                                  {@code null}
     * @throws IllegalArgumentException if a key or field id is not valid, a former key repeats or equals the key, two
     *                                  aspects share a payload type, or the instance limit is below 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CharacterContent {
        Checks.key(key, "a character");
        formerKeys = List.copyOf(formerKeys);
        for (final String former : formerKeys) {
            Checks.key(former, "a character");
            if (former.equals(key)) {
                throw new IllegalArgumentException("A character's former keys do not hold its key " + key);
            }
        }
        Checks.distinct(formerKeys, former -> former, "former keys");
        Objects.requireNonNull(inherits, "inherits");
        Objects.requireNonNull(values, "values");
        aspects = List.copyOf(aspects);
        Checks.distinct(aspects, ContributedPayload::type, "aspects");
        final Map<String, JsonNode> copy = new LinkedHashMap<>();
        Objects.requireNonNull(fields, "fields").forEach((id, value) ->
                copy.put(Checks.key(id, "a field"), Objects.requireNonNull(value, "value").deepCopy()));
        fields = Collections.unmodifiableMap(copy);
        Objects.requireNonNull(instanceLimit, "instanceLimit").ifPresent(limit -> {
            if (limit < 1) {
                throw new IllegalArgumentException("An instance limit is at least 1, not " + limit);
            }
        });
    }

    /**
     * Returns the project's own fields, as copies a caller may change.
     *
     * @return the fields by id
     */
    @NotNull
    @Override
    public Map<String, JsonNode> fields() {
        final Map<String, JsonNode> copy = new LinkedHashMap<>();
        this.fields.forEach((id, value) -> copy.put(id, value.deepCopy()));
        return Collections.unmodifiableMap(copy);
    }
}
