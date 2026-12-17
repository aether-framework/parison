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

package de.splatgames.parison.module.api.payload;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.payload.internal.PayloadMigration;
import de.splatgames.parison.module.api.payload.internal.PayloadSearch;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Data one module keeps inside another module's document, stored with the type and the data version its contributor
 * wrote it in.
 *
 * <h2>For a host</h2>
 * A host that lets other modules attach data to its items stores each attachment as a {@code ContributedPayload},
 * written with {@link #CODEC}, and never looks into {@link #data()}: the data is the contributor's. Parison finds
 * the payloads of a document exactly where the host's codec decodes them with {@link #CODEC}, and nowhere else, so
 * the host needs nothing else for versioning:
 * <ul>
 *   <li>when a document is read, each payload whose contributor is installed, enabled in the document's project and
 *       declares a newer data version is migrated by the contributor's own fixes for the answer; a read never writes,
 *       and the migration is stored with the next save or with an import;</li>
 *   <li>a payload whose contributor is not installed or turned off in the project, or whose fixes fail, or that is
 *       newer than the installed contributor, is left exactly as it is, and the host keeps it on every save and in
 *       every export, as it keeps any value of its own;</li>
 *   <li>the references inside a payload are found with the codec its contributor declared for the type
 *       ({@link de.splatgames.parison.module.api.ModuleSpec#payload(PayloadType, DataVersion,
 *       de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap, Codec)}), when the payload is in the
 *       contributor's current data version, and count like the host's own: "used in" names the host's document, a
 *       file they point at cannot be deleted, and an import points them at the files and documents it brings. While
 *       the contributor cannot read the payload (not installed, another data version, or its codec refuses the data),
 *       the references found last stay.</li>
 * </ul>
 * A value of the payload's form that the host's codec does not decode as a payload, such as one inside free-form data
 * the host keeps, is never treated as one.
 * So a host must write a payload back as it read it unless the person changed what the payload belongs to; a host
 * that drops a payload loses another module's data.
 *
 * <h2>For a contributor</h2>
 * A contributor makes a payload of a value with {@link #of(PayloadType, DataVersion, Codec, Object)} and reads one
 * with {@link #read(DataVersion, Codec)}, which answers only for a payload in the contributor's current version: a
 * payload in that version is one Parison migrated, any other is one it could not, and the contributor treats it as
 * unknown. {@link #find(List, PayloadType, DataVersion, Codec)} finds and reads the payload of one type in a host's
 * list, with the same version check:
 * {@snippet lang=java id=readPayload :
 * final ContributedPayload payload = ContributedPayload.of(NpcModule.SPOT, SpotData.CURRENT, Spot.CODEC,
 *         new Spot("Bram", "down"));
 * final Optional<Spot> spot = payload.read(SpotData.CURRENT, Spot.CODEC);
 * final Optional<Spot> inList = ContributedPayload.find(List.of(payload), NpcModule.SPOT, SpotData.CURRENT,
 *         Spot.CODEC);
 * }
 * {@link #read(Codec)} reads the data whatever its version; use it only where the version was checked.
 *
 * <h2>Stored form</h2>
 * A map of exactly three fields:
 * <pre>{@code
 * {"$payload": "acme.npc:spot", "version": 2, "data": {"character": "Bram", "facing": "down"}}
 * }</pre>
 * {@code $payload} is the type's id, {@code version} a positive whole number and {@code data} any JSON value. A host
 * must not use the field name {@code $payload} for anything else.
 *
 * <p>Instances are immutable and thread-safe; the data is copied on the way in and out.
 *
 * @param type    the payload's type, which names its contributor
 * @param version the data version the contributor wrote it in
 * @param data    the contributor's data
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PayloadType
 * @see PayloadDefinition
 */
public record ContributedPayload(@NotNull PayloadType type, @NotNull DataVersion version, @NotNull JsonNode data) {

    /**
     * The field that names the type and marks a map as a payload.
     */
    public static final String TYPE_FIELD = "$payload";

    /**
     * The field that holds the data version.
     */
    public static final String VERSION_FIELD = "version";

    /**
     * The field that holds the data.
     */
    public static final String DATA_FIELD = "data";

    /**
     * The codec of the stored form described on the class.
     *
     * <p>Decoding fails, with a message that names the field, when the value is not a map, when a field is missing or
     * has the wrong type, when the type is not a payload type id, when the version is not positive, or when the map
     * has another field.
     */
    public static final Codec<ContributedPayload> CODEC = new PayloadCodec();

    /**
     * The JSON Schema of the stored form, so a tool or action record with a payload component has a derivable schema:
     * an object with exactly the fields {@code $payload} (a string), {@code version} (a whole number of at least 1)
     * and {@code data} (any JSON value).
     */
    @NotNull
    public static final JsonNode SCHEMA = schema();

    /**
     * Validates the components and copies the data.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code version} is not positive
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ContributedPayload {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(data, "data");
        if (version.getVersion() < 1) {
            throw new IllegalArgumentException("The payload " + type + " has data version " + version.getVersion()
                    + "; data versions start at 1");
        }
        data = data.deepCopy();
    }

    /**
     * Returns the payload of a value.
     *
     * @param <T>     the Java type of the value
     * @param type    the payload's type
     * @param version the data version the value is in, the contributor's current one
     * @param codec   the codec of the value
     * @param value   the value
     * @return the payload
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the codec cannot encode the value, or {@code version} is not positive
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static <T> ContributedPayload of(@NotNull final PayloadType type,
                                            @NotNull final DataVersion version,
                                            @NotNull final Codec<T> codec,
                                            @NotNull final T value) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(value, "value");
        final DataResult<JsonNode> encoded = codec.encodeStart(JsonNodeOps.INSTANCE, value);
        return new ContributedPayload(type, version, encoded.getOrThrow(message -> new IllegalArgumentException(
                "The payload " + type + " cannot be encoded: " + message)));
    }

    /**
     * Returns the data, as a copy.
     *
     * @return the contributor's data
     */
    @NotNull
    @Override
    public JsonNode data() {
        return this.data.deepCopy();
    }

    /**
     * Reads the data with the contributor's codec.
     *
     * @param <T>   the Java type of the value
     * @param codec the codec of the value
     * @return the value, or the codec's error
     * @throws NullPointerException if {@code codec} is {@code null}
     */
    @NotNull
    public <T> DataResult<T> read(@NotNull final Codec<T> codec) {
        Objects.requireNonNull(codec, "codec");
        return codec.parse(JsonNodeOps.INSTANCE, this.data.deepCopy());
    }

    /**
     * Reads the data with the contributor's codec if the payload is in the contributor's current data version.
     *
     * <p>A payload in another version is one Parison could not migrate, because the contributor is not enabled, its
     * fixes failed or the payload is newer than the installed contributor; its data has another shape, so it is not
     * read, and the answer is empty, as it is when the codec refuses the data.
     *
     * @param <T>     the Java type of the value
     * @param current the contributor's current data version, the one it declares the payload type with
     * @param codec   the codec of the value in that version
     * @return the value, or empty for a payload in another version or data the codec refuses
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    public <T> Optional<T> read(@NotNull final DataVersion current, @NotNull final Codec<T> codec) {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(codec, "codec");
        return this.version.equals(current) ? this.read(codec).result() : Optional.empty();
    }

    /**
     * Finds the payload of one type in a host's list, such as the aspects of a character.
     *
     * <p>A host keeps at most one payload of each type in such a list; where it holds more, the first counts.
     *
     * @param payloads the host's payloads
     * @param type     the payload type
     * @return the payload, or empty if the list holds none of the type
     * @throws NullPointerException if an argument is {@code null} or {@code payloads} contains {@code null}
     * @since 0.1.0
     */
    @NotNull
    public static Optional<ContributedPayload> find(@NotNull final List<ContributedPayload> payloads,
                                                    @NotNull final PayloadType type) {
        Objects.requireNonNull(payloads, "payloads");
        Objects.requireNonNull(type, "type");
        for (final ContributedPayload payload : payloads) {
            if (Objects.requireNonNull(payload, "payload").type().equals(type)) {
                return Optional.of(payload);
            }
        }
        return Optional.empty();
    }

    /**
     * Finds the payload of one type in a host's list and reads it, if it is in the contributor's current data
     * version; see {@link #read(DataVersion, Codec)} and the example on the class.
     *
     * @param <T>      the Java type of the value
     * @param payloads the host's payloads
     * @param type     the payload type
     * @param current  the contributor's current data version
     * @param codec    the codec of the value in that version
     * @return the value, or empty if the list holds none of the type, or one in another version, or one the codec
     *         refuses
     * @throws NullPointerException if an argument is {@code null} or {@code payloads} contains {@code null}
     * @since 0.1.0
     */
    @NotNull
    public static <T> Optional<T> find(@NotNull final List<ContributedPayload> payloads,
                                       @NotNull final PayloadType type,
                                       @NotNull final DataVersion current,
                                       @NotNull final Codec<T> codec) {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(codec, "codec");
        return find(payloads, type).flatMap(payload -> payload.read(current, codec));
    }

    /**
     * Returns a copy in another version with other data, as a migration makes it.
     *
     * @param newVersion the data version of {@code newData}
     * @param newData    the data
     * @return the copy
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code newVersion} is not positive
     */
    @NotNull
    @Contract("_, _ -> new")
    public ContributedPayload withData(@NotNull final DataVersion newVersion, @NotNull final JsonNode newData) {
        return new ContributedPayload(this.type, newVersion, newData);
    }

    /**
     * Builds {@link #SCHEMA}.
     *
     * @return the schema of the stored form
     */
    @NotNull
    private static JsonNode schema() {
        final ObjectNode schema = JsonNodeFactory.instance.objectNode();
        schema.put("type", "object");
        final ObjectNode properties = schema.putObject("properties");
        properties.putObject(TYPE_FIELD).put("type", "string")
                .put("description", "The payload type's id, <module>:<name>");
        properties.putObject(VERSION_FIELD).put("type", "integer").put("minimum", 1)
                .put("description", "The data version the contributor wrote the data in");
        properties.putObject(DATA_FIELD).put("description", "The contributor's data");
        schema.putArray("required").add(TYPE_FIELD).add(VERSION_FIELD).add(DATA_FIELD);
        schema.put("additionalProperties", false);
        return schema;
    }

    /**
     * Encodes and decodes the stored form of a payload.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PayloadCodec implements Codec<ContributedPayload> {

        /**
         * Creates the codec.
         */
        PayloadCodec() {
        }

        /**
         * Encodes a payload as a map of its three fields.
         *
         * @param <T>    the data representation
         * @param input  the payload
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the encoded map
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final ContributedPayload input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            T result = ops.emptyMap();
            result = ops.set(result, TYPE_FIELD, ops.createString(input.type().id()));
            result = ops.set(result, VERSION_FIELD, ops.createInt(input.version().getVersion()));
            result = ops.set(result, DATA_FIELD, ops.convertTo(JsonNodeOps.INSTANCE, input.data));
            PayloadSearch.record(input, result);
            return DataResult.success(result);
        }

        /**
         * Decodes a payload.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the stored map
         * @return the payload paired with the representation's empty value, or an error that names the field
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<ContributedPayload, T>> decode(@NotNull final DynamicOps<T> ops,
                                                                  @NotNull final T input) {
            if (!ops.isMap(input)) {
                return DataResult.error("A contributed payload is a map with the fields " + TYPE_FIELD + ", "
                        + VERSION_FIELD + " and " + DATA_FIELD);
            }
            final T typeField = ops.get(input, TYPE_FIELD);
            if (typeField == null || !ops.isString(typeField)) {
                return DataResult.error("A contributed payload needs " + TYPE_FIELD + ", the id of its type");
            }
            final String id = ops.getStringValue(typeField).result().orElseThrow();
            final PayloadType type = PayloadType.parse(id);
            if (type == null) {
                return DataResult.error("The " + TYPE_FIELD + " \"" + id + "\" is not a payload type id such as "
                        + "acme.npc:spot");
            }
            final T versionField = ops.get(input, VERSION_FIELD);
            final Number version = versionField == null || !ops.isNumber(versionField) ? null
                    : ops.getNumberValue(versionField).result().orElse(null);
            if (version == null || version.doubleValue() != Math.rint(version.doubleValue())
                    || version.doubleValue() < 1 || version.doubleValue() > Integer.MAX_VALUE) {
                return DataResult.error("The payload " + id + " needs " + VERSION_FIELD + ", a positive whole "
                        + "number");
            }
            final T dataField = ops.get(input, DATA_FIELD);
            if (dataField == null) {
                return DataResult.error("The payload " + id + " needs " + DATA_FIELD);
            }
            final String extra = extraField(ops, input);
            if (extra != null) {
                return DataResult.error("The payload " + id + " has a field " + extra + "; a payload has only "
                        + TYPE_FIELD + ", " + VERSION_FIELD + " and " + DATA_FIELD);
            }
            return DataResult.success(Pair.of(PayloadMigration.apply(new ContributedPayload(type,
                    new DataVersion(version.intValue()), JsonNodeOps.INSTANCE.convertTo(ops, dataField))),
                    ops.empty()));
        }

        /**
         * Finds a field a payload does not have.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the stored map
         * @return the name of the first such field, or {@code null} if there is none
         */
        @Nullable
        private static <T> String extraField(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            return ops.getMapEntries(input).result().flatMap(entries -> entries
                    .map(entry -> ops.getStringValue(entry.first()).result().orElse(""))
                    .filter(name -> !name.equals(TYPE_FIELD) && !name.equals(VERSION_FIELD)
                            && !name.equals(DATA_FIELD))
                    .findFirst()).orElse(null);
        }
    }
}
