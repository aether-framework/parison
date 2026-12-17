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

package de.splatgames.parison.npc.api.extension;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldViolation;
import de.splatgames.parison.module.api.payload.PayloadContribution;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Data a module adds to characters, such as an engine's sprite settings: a payload type stored in
 * {@link de.splatgames.parison.npc.api.character.CharacterContent#aspects()}, shown as a section of the character.
 *
 * <p>A module contributes one to {@link de.splatgames.parison.npc.api.NpcApi#ASPECTS} for each payload type it adds to
 * characters and declares the payload type with its codec and data versions in its own {@code define}. A character
 * holds at most one payload of each type; lists go inside the payload.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>{@link #schema()}: an aspect with a field schema needs no browser code of its own. The Characters editor
 *       shows its section as a form of the schema's fields, and the payload's data is the form's object. An aspect
 *       without one brings its own section. Reference fields in the schema are tracked, so the referenced document
 *       shows the character under "used in" and is not deleted while it is used, only when the module declares the
 *       payload type with its codec, through
 *       {@link de.splatgames.parison.module.api.ModuleSpec#payload(PayloadType, DataVersion,
 *       de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap,
 *       de.splatgames.aether.datafixers.api.codec.Codec)};
 *       a payload declared without a codec is stored and shown, but the references inside it are not found.</li>
 *   <li>{@link #defaultData()}: the data a new aspect starts with, in the payload's current data version; it has to
 *       pass the schema if there is one.</li>
 *   <li>{@link #inheritable()}: whether a character takes the aspect from its archetype when it has none of its own.
 *       An aspect that is not inheritable belongs to the character alone, such as a unique sprite: a character's
 *       resolved values never carry it from an archetype.</li>
 *   <li>{@link #version()}: the payload type's current data version, the one the module declares the payload with.
 *       The editor stamps a new aspect with it, so the start data is never migrated by fixes it does not need, and
 *       readers such as {@link de.splatgames.parison.npc.api.Characters#aspect(
 *       de.splatgames.parison.npc.api.reference.CharacterRef, PayloadType, DataVersion,
 *       de.splatgames.aether.datafixers.api.codec.Codec)} read only payloads in it. When the module loads, an aspect
 *       whose version is not the declared current version, or whose payload type the module does not declare, is
 *       refused with a reason, so a version step taken in the payload but not here shows up at once. Pass the same
 *       constant as to {@code module.payload}; a payload type still at its first version may leave it out:
 *       {@snippet lang=java :
 *       CharacterAspect aspect = CharacterAspect.of(SPRITE, SpriteData.CURRENT, LocalizedText.of("Sprite"));
 *       }</li>
 *   <li>The data of an aspect whose module is not present in a project stays in the character untouched: it is
 *       stored, copied and inherited as it is, and shown again when the module comes back.</li>
 * </ul>
 *
 * <h2>Usage</h2>
 * A module that keeps a shop on characters declares the payload with its codec and contributes the aspect from its
 * integration with the characters module; the schema gives the shop a form without browser code:
 *
 * {@snippet lang=java id=contributeAspect :
 * spec.contribute(NpcApi.ASPECTS, CharacterAspect.of(ShopsModule.SHOP, ShopData.CURRENT,
 *                 LocalizedText.of("Shop", Map.of("de", "Laden")))
 *         .withSchema(FieldSchema.of(
 *                 Field.of("open", LocalizedText.of("Open"), FieldType.BOOL),
 *                 Field.of("wares", LocalizedText.of("Wares"), FieldType.listOf(FieldType.group(
 *                         Field.of("item", LocalizedText.of("Item"), FieldType.TEXT),
 *                         Field.of("price", LocalizedText.of("Price"), FieldType.INT)))))));
 * }
 *
 * <p>Instances are immutable and thread-safe; the default data is copied on the way in and out.
 *
 * @param type        the payload type the aspect's data is stored as, created by the contributing module
 * @param title       the title of the aspect's section
 * @param schema      the fields of the aspect's data, or empty for an aspect with its own section
 * @param defaultData the data a new aspect starts with, or empty for the schema's defaults or an empty object
 * @param inheritable whether characters inherit the aspect from their archetype
 * @param version     the payload type's current data version, at least 1
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.npc.api.NpcApi#ASPECTS
 */
public record CharacterAspect(@NotNull PayloadType type,
                              @NotNull LocalizedText title,
                              @NotNull Optional<FieldSchema> schema,
                              @NotNull Optional<JsonNode> defaultData,
                              boolean inheritable,
                              @NotNull DataVersion version) implements PayloadContribution {

    /**
     * Validates the components and copies the default data.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the default data is not an object, or does not pass the schema, or the
     *                                  version is below 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CharacterAspect {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(version, "version");
        if (version.getVersion() < 1) {
            throw new IllegalArgumentException("The aspect " + type.id() + " has data version "
                    + version.getVersion() + "; data versions start at 1");
        }
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(defaultData, "defaultData");
        defaultData = defaultData.map(JsonNode::deepCopy);
        if (defaultData.isPresent()) {
            if (!defaultData.get().isObject()) {
                throw new IllegalArgumentException("The default data of the aspect " + type.id()
                        + " is an object, unlike " + defaultData.get());
            }
            if (schema.isPresent()) {
                final List<FieldViolation> violations = schema.get().check(defaultData.get());
                if (!violations.isEmpty()) {
                    throw new IllegalArgumentException("The default data of the aspect " + type.id()
                            + " does not pass its schema: " + violations);
                }
            }
        }
    }

    /**
     * Creates an inheritable aspect with its own section and no default data, for a payload type at its first data
     * version.
     *
     * @param type  the payload type
     * @param title the title of the section
     * @return the aspect
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static CharacterAspect of(@NotNull final PayloadType type, @NotNull final LocalizedText title) {
        return of(type, new DataVersion(1), title);
    }

    /**
     * Creates an inheritable aspect with its own section and no default data, for a payload type at a data version.
     *
     * @param type    the payload type
     * @param version the payload type's current data version, as the module declares the payload
     * @param title   the title of the section
     * @return the aspect
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the version is below 1
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static CharacterAspect of(@NotNull final PayloadType type,
                                     @NotNull final DataVersion version,
                                     @NotNull final LocalizedText title) {
        return new CharacterAspect(type, title, Optional.empty(), Optional.empty(), true, version);
    }

    /**
     * Returns the default data, copied.
     *
     * @return the data a new aspect starts with, or empty
     */
    @NotNull
    @Override
    public Optional<JsonNode> defaultData() {
        return this.defaultData.map(JsonNode::deepCopy);
    }

    /**
     * Returns this aspect with a field schema, so the editor shows it as a form.
     *
     * @param fields the fields of the aspect's data
     * @return the changed aspect
     * @throws NullPointerException     if {@code fields} is {@code null}
     * @throws IllegalArgumentException if the default data does not pass the schema
     */
    @NotNull
    @Contract("_ -> new")
    public CharacterAspect withSchema(@NotNull final FieldSchema fields) {
        return new CharacterAspect(this.type, this.title, Optional.of(Objects.requireNonNull(fields, "fields")),
                this.defaultData, this.inheritable, this.version);
    }

    /**
     * Returns this aspect with the data a new aspect starts with.
     *
     * @param data the data, an object in the payload's current data version
     * @return the changed aspect
     * @throws NullPointerException     if {@code data} is {@code null}
     * @throws IllegalArgumentException if the data is not an object or does not pass the schema
     */
    @NotNull
    @Contract("_ -> new")
    public CharacterAspect withDefault(@NotNull final JsonNode data) {
        return new CharacterAspect(this.type, this.title, this.schema, Optional.of(Objects.requireNonNull(data,
                "data")), this.inheritable, this.version);
    }

    /**
     * Returns this aspect as one that belongs to each character alone and is never inherited from an archetype.
     *
     * @return the changed aspect
     */
    @NotNull
    @Contract("-> new")
    public CharacterAspect asNotInherited() {
        return new CharacterAspect(this.type, this.title, this.schema, this.defaultData, false, this.version);
    }

    /**
     * Returns this aspect with the payload type's current data version.
     *
     * @param current the data version, as the module declares the payload
     * @return the changed aspect
     * @throws NullPointerException     if {@code current} is {@code null}
     * @throws IllegalArgumentException if the version is below 1
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> new")
    public CharacterAspect withVersion(@NotNull final DataVersion current) {
        return new CharacterAspect(this.type, this.title, this.schema, this.defaultData, this.inheritable,
                Objects.requireNonNull(current, "current"));
    }

    /**
     * Returns the data a new aspect of this kind starts with: the default data if there is one, else the schema's
     * field defaults, else an empty object.
     *
     * @return the start data, a new object
     */
    @NotNull
    public JsonNode startData() {
        if (this.defaultData.isPresent()) {
            return this.defaultData.get().deepCopy();
        }
        final ObjectNode start = JsonNodeFactory.instance.objectNode();
        this.schema.ifPresent(fields -> fields.resolved().forEach(field -> field.defaultValue()
                .ifPresent(value -> start.set(field.id(), value.deepCopy()))));
        return start;
    }

    /**
     * Describes the aspect for the browser: {@code type}, {@code title} (the text under {@code en}, then its
     * translations by tag), {@code inheritable}, {@code version} (the payload's current data version, which a new
     * aspect is stamped with), and {@code schema} in the form of {@link FieldSchema#CODEC} and {@code start}, the
     * start data, when there are.
     *
     * @return the description, a new object
     */
    @NotNull
    public ObjectNode describe() {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("type", this.type.id());
        final ObjectNode text = node.putObject("title");
        text.put("en", this.title.text());
        for (final Map.Entry<String, String> translation : this.title.translations().entrySet()) {
            if (!translation.getKey().equals("en")) {
                text.put(translation.getKey(), translation.getValue());
            }
        }
        node.put("inheritable", this.inheritable);
        node.put("version", this.version.getVersion());
        this.schema.ifPresent(fields -> node.set("schema", FieldSchema.CODEC.encodeStart(JsonNodeOps.INSTANCE,
                fields).getOrThrow(IllegalStateException::new)));
        node.set("start", this.startData());
        return node;
    }
}
