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
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The codec of {@link CharacterContent}, written by hand because the team's field values are free JSON and the
 * instance limit an {@link OptionalInt}, which record derivation does not take.
 *
 * <p>Everything else is delegated: the values to their derived codec, the archetype to its marked codec, the aspects
 * to {@link ContributedPayload#CODEC}. A team field value is kept exactly as stored; an object in it of the form of a
 * document reference ({@code {"document": "<id>"}}) or of a file ({@code {"asset": "<id>"}}, optionally with
 * {@code "revision"}), which is how the core field schema stores reference and file fields, is written through the
 * marked codec of its kind, so a reference search finds it wherever it sits in the value.
 *
 * <p>The codec builds its JSON with {@link JsonNodeOps} and converts the result to the caller's operations, which
 * keeps every node a marked codec wrote when the caller works in {@link JsonNodeOps} too, as a reference search does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterJson implements Codec<CharacterContent> {

    /**
     * The field of the export key.
     */
    static final String KEY = "key";

    /**
     * The field of the former export keys.
     */
    static final String FORMER_KEYS = "formerKeys";

    /**
     * The field of the archetype inherited from.
     */
    static final String INHERITS = "inherits";

    /**
     * The field of the own values.
     */
    static final String VALUES = "values";

    /**
     * The field of the own aspects.
     */
    static final String ASPECTS = "aspects";

    /**
     * The field of the team's field values.
     */
    static final String FIELDS = "fields";

    /**
     * The field of the instance limit.
     */
    static final String INSTANCE_LIMIT = "instanceLimit";

    /**
     * Creates JSON nodes.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The derived codec of the values.
     */
    @NotNull
    private final Codec<CharacterValues> values = RecordCodecs.derive(CharacterValues.class);

    /**
     * Creates the codec.
     */
    CharacterJson() {
        // The derived codec of the values is built here, once.
    }

    /**
     * Encodes a character.
     *
     * @param <T>    the data representation
     * @param input  the character
     * @param ops    the operations of the data representation
     * @param prefix ignored; the result is a map of its own
     * @return the stored form, or the error of a part that does not encode
     */
    @NotNull
    @Override
    public <T> DataResult<T> encode(@NotNull final CharacterContent input, @NotNull final DynamicOps<T> ops,
                                    @NotNull final T prefix) {
        final JsonNodeOps json = JsonNodeOps.INSTANCE;
        final ObjectNode node = NODES.objectNode();
        node.put(KEY, input.key());
        final ArrayNode former = node.putArray(FORMER_KEYS);
        input.formerKeys().forEach(former::add);
        if (input.inherits().isPresent()) {
            final DataResult<JsonNode> inherits = ArchetypeRef.CODEC.encodeStart(json, input.inherits().get());
            if (inherits.isError()) {
                return DataResult.error(inherits.error().orElse("The archetype does not encode"));
            }
            node.set(INHERITS, inherits.result().orElseThrow());
        }
        final DataResult<JsonNode> values = this.values.encodeStart(json, input.values());
        if (values.isError()) {
            return DataResult.error(values.error().orElse("The values do not encode"));
        }
        node.set(VALUES, values.result().orElseThrow());
        final ArrayNode aspects = node.putArray(ASPECTS);
        for (final ContributedPayload aspect : input.aspects()) {
            final DataResult<JsonNode> encoded = ContributedPayload.CODEC.encodeStart(json, aspect);
            if (encoded.isError()) {
                return DataResult.error(encoded.error().orElse("An aspect does not encode"));
            }
            aspects.add(encoded.result().orElseThrow());
        }
        final ObjectNode fields = node.putObject(FIELDS);
        input.fields().forEach((id, value) -> fields.set(id, marked(value)));
        input.instanceLimit().ifPresent(limit -> node.put(INSTANCE_LIMIT, limit));
        return DataResult.success(ops.convertTo(json, node));
    }

    /**
     * Decodes a character.
     *
     * @param <T>   the data representation
     * @param ops   the operations of the data representation
     * @param input the stored form
     * @return the character, or an error naming the part that does not decode
     */
    @NotNull
    @Override
    public <T> DataResult<Pair<CharacterContent, T>> decode(@NotNull final DynamicOps<T> ops,
                                                            @NotNull final T input) {
        final JsonNodeOps json = JsonNodeOps.INSTANCE;
        final JsonNode node = json.convertTo(ops, input);
        if (!node.isObject()) {
            return DataResult.error("A character is an object, not " + node.getNodeType());
        }
        try {
            final JsonNode key = node.get(KEY);
            if (key == null || !key.isString()) {
                return DataResult.error("A character has an export key as text in \"key\"");
            }
            final List<String> formerKeys = new ArrayList<>();
            final JsonNode former = node.get(FORMER_KEYS);
            if (former != null) {
                if (!former.isArray()) {
                    return DataResult.error("A character's former keys are a list of texts");
                }
                for (final JsonNode element : former) {
                    if (!element.isString()) {
                        return DataResult.error("A character's former keys are a list of texts, not " + element);
                    }
                    formerKeys.add(element.stringValue());
                }
            }
            Optional<ArchetypeRef> inherits = Optional.empty();
            final JsonNode inheritsNode = node.get(INHERITS);
            if (inheritsNode != null) {
                final DataResult<ArchetypeRef> parsed = ArchetypeRef.CODEC.parse(json, inheritsNode);
                if (parsed.isError()) {
                    return DataResult.error("A character's archetype: " + parsed.error().orElse(""));
                }
                inherits = parsed.result();
            }
            CharacterValues values = CharacterValues.INHERIT_ALL;
            final JsonNode valuesNode = node.get(VALUES);
            if (valuesNode != null) {
                final DataResult<CharacterValues> parsed = this.values.parse(json, valuesNode);
                if (parsed.isError()) {
                    return DataResult.error("A character's values: " + parsed.error().orElse(""));
                }
                values = parsed.result().orElseThrow();
            }
            final List<ContributedPayload> aspects = new ArrayList<>();
            final JsonNode aspectsNode = node.get(ASPECTS);
            if (aspectsNode != null) {
                if (!aspectsNode.isArray()) {
                    return DataResult.error("A character's aspects are a list");
                }
                for (final JsonNode element : aspectsNode) {
                    final DataResult<ContributedPayload> parsed = ContributedPayload.CODEC.parse(json, element);
                    if (parsed.isError()) {
                        return DataResult.error("A character's aspect: " + parsed.error().orElse(""));
                    }
                    aspects.add(parsed.result().orElseThrow());
                }
            }
            final Map<String, JsonNode> fields = new LinkedHashMap<>();
            final JsonNode fieldsNode = node.get(FIELDS);
            if (fieldsNode != null) {
                if (!fieldsNode.isObject()) {
                    return DataResult.error("A character's fields are an object keyed by field id");
                }
                fieldsNode.properties().forEach(entry -> fields.put(entry.getKey(), entry.getValue()));
            }
            OptionalInt instanceLimit = OptionalInt.empty();
            final JsonNode limit = node.get(INSTANCE_LIMIT);
            if (limit != null) {
                if (!limit.isIntegralNumber() || !limit.canConvertToInt()) {
                    return DataResult.error("A character's instance limit is a whole number, not " + limit);
                }
                instanceLimit = OptionalInt.of(limit.intValue());
            }
            return DataResult.success(Pair.of(new CharacterContent(key.stringValue(), formerKeys, inherits, values,
                    aspects, fields, instanceLimit), ops.empty()));
        } catch (final IllegalArgumentException | NullPointerException refused) {
            return DataResult.error("A character is refused: " + refused.getMessage());
        }
    }

    /**
     * Copies a team field value, writing each object of the form of a document reference or a file through the
     * marked codec of its kind.
     *
     * @param value the stored value
     * @return an equal value whose references a running reference search records
     */
    @NotNull
    static JsonNode marked(@NotNull final JsonNode value) {
        if (value.isArray()) {
            final ArrayNode copy = NODES.arrayNode();
            value.forEach(element -> copy.add(marked(element)));
            return copy;
        }
        if (!value.isObject()) {
            return value.deepCopy();
        }
        if (value.size() == 1 && value.has(DocumentRef.DOCUMENT_FIELD)) {
            final Optional<JsonNode> reference = DocumentRef.CODEC.parse(JsonNodeOps.INSTANCE, value).result()
                    .flatMap(ref -> DocumentRef.CODEC.encodeStart(JsonNodeOps.INSTANCE, ref).result());
            if (reference.isPresent() && reference.get().equals(value)) {
                return reference.get();
            }
        }
        if (value.has(AssetRef.ASSET_FIELD) && (value.size() == 1
                || (value.size() == 2 && value.has(AssetRef.REVISION_FIELD)))) {
            final Optional<JsonNode> reference = AssetRef.CODEC.parse(JsonNodeOps.INSTANCE, value).result()
                    .flatMap(ref -> AssetRef.CODEC.encodeStart(JsonNodeOps.INSTANCE, ref).result());
            if (reference.isPresent() && reference.get().equals(value)) {
                return reference.get();
            }
        }
        final ObjectNode copy = NODES.objectNode();
        value.properties().forEach(entry -> copy.set(entry.getKey(), marked(entry.getValue())));
        return copy;
    }

    /**
     * Names the codec.
     *
     * @return {@code CharacterContent.CODEC}
     */
    @NotNull
    @Override
    public String toString() {
        return "CharacterContent.CODEC";
    }
}
