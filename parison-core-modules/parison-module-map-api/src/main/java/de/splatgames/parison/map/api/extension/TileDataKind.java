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

package de.splatgames.parison.map.api.extension;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.node.ObjectNode;

/**
 * Typed data per tile of a tileset, as another module contributes it to {@link MapApi#TILE_DATA}: a collision mask,
 * tags, a walk cost.
 *
 * <p>The data lives in one of two forms. In {@link Form#PROPERTIES} it is the tile's own properties, typed by the
 * kind's schema and written to the TSX as Tiled writes them. In {@link Form#PAYLOAD} it is the tile's payload of the
 * kind's {@link PayloadType}, which the contributor declares and migrates; a TSX never carries it, and the
 * contributor writes it to a file of its own if its engine needs one, such as a sidecar beside the TSX. Its id is the
 * contributor's id, a colon and its {@link #name()}.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=tileDataKind :
 * spec.contribute(MapApi.TILE_DATA, TileDataKind.builder("mask")
 *         .displayName(LocalizedText.of("Collision mask"))
 *         .payload(MASK)
 *         .build());
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapApi#TILE_DATA
 */
public final class TileDataKind {

    /**
     * The kind's name.
     */
    @NotNull
    private final String name;

    /**
     * The name people see.
     */
    @NotNull
    private final LocalizedText displayName;

    /**
     * Where the data lives.
     */
    @NotNull
    private final Form form;

    /**
     * The payload type, for {@link Form#PAYLOAD}.
     */
    @Nullable
    private final PayloadType payload;

    /**
     * The schema.
     */
    @NotNull
    private final PropertySchema schema;

    /**
     * Creates a kind from a builder.
     *
     * @param builder the builder
     */
    private TileDataKind(@NotNull final Builder builder) {
        this.name = builder.name;
        this.displayName = builder.displayName == null ? LocalizedText.of(builder.name) : builder.displayName;
        this.form = builder.payload == null ? Form.PROPERTIES : Form.PAYLOAD;
        this.payload = builder.payload;
        this.schema = builder.schema;
    }

    /**
     * Starts a kind.
     *
     * @param name the kind's name, 1 to 48 lower-case letters, digits and single inner hyphens, starting with a letter
     * @return the builder
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name breaks the rule
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder builder(@NotNull final String name) {
        return new Builder(Describe.name("tile data", Objects.requireNonNull(name, "name")));
    }

    /**
     * Returns the kind's name.
     *
     * @return the name
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns the name people see.
     *
     * @return the display name; the kind's name unless one was given
     */
    @NotNull
    public LocalizedText displayName() {
        return this.displayName;
    }

    /**
     * Returns where the data lives.
     *
     * @return {@link Form#PAYLOAD} when the kind has a payload type, {@link Form#PROPERTIES} otherwise
     */
    @NotNull
    public Form form() {
        return this.form;
    }

    /**
     * Returns the payload type of the data.
     *
     * @return the type, or empty for data in the tile's properties
     */
    @NotNull
    public Optional<PayloadType> payload() {
        return Optional.ofNullable(this.payload);
    }

    /**
     * Returns the schema of the data in the tile's properties.
     *
     * @return the schema; {@link PropertySchema#EMPTY} unless one was given
     */
    @NotNull
    public PropertySchema schema() {
        return this.schema;
    }

    /**
     * Describes the kind for the browser.
     *
     * <p>The description is {@code {"name", "displayName", "form", "schema"}} and {@code "payload"}, the payload type's
     * id, for data in a payload; the form is {@code properties} or {@code payload}.
     *
     * @return the description
     */
    @NotNull
    public ObjectNode describe() {
        final ObjectNode node = Describe.NODES.objectNode();
        node.put("name", this.name);
        node.set("displayName", Describe.text(this.displayName));
        node.put("form", this.form.name().toLowerCase(Locale.ROOT));
        if (this.payload != null) {
            node.put("payload", this.payload.id());
        }
        node.set("schema", Describe.schema(this.schema));
        return node;
    }

    /**
     * Names the kind.
     *
     * @return for example {@code TileDataKind[mask payload]}
     */
    @NotNull
    @Override
    public String toString() {
        return "TileDataKind[" + this.name + " " + this.form.name().toLowerCase(Locale.ROOT) + "]";
    }

    /**
     * Where a tile's data lives.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Form {

        /**
         * In the tile's properties, typed by the schema and written to the TSX.
         */
        PROPERTIES,

        /**
         * In the tile's payload of the kind's type, never written to the TSX.
         */
        PAYLOAD
    }

    /**
     * Collects a kind's attributes.
     *
     * <p>Instances are not thread-safe; use one per kind.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * The name.
         */
        @NotNull
        private final String name;

        /**
         * The display name, if given.
         */
        @Nullable
        private LocalizedText displayName;

        /**
         * The payload type, if given.
         */
        @Nullable
        private PayloadType payload;

        /**
         * The schema.
         */
        @NotNull
        private PropertySchema schema = PropertySchema.EMPTY;

        /**
         * Starts a kind.
         *
         * @param name the checked name
         */
        private Builder(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Sets the name people see.
         *
         * @param text the name
         * @return this builder
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder displayName(@NotNull final LocalizedText text) {
            this.displayName = Objects.requireNonNull(text, "text");
            return this;
        }

        /**
         * Keeps the data in a payload of a type the contributor declares with
         * {@link de.splatgames.parison.module.api.ModuleSpec#payload}.
         *
         * @param type the payload type
         * @return this builder
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder payload(@NotNull final PayloadType type) {
            this.payload = Objects.requireNonNull(type, "type");
            return this;
        }

        /**
         * Sets the schema of data kept in the tile's properties.
         *
         * @param properties the schema
         * @return this builder
         * @throws NullPointerException if {@code properties} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder schema(@NotNull final PropertySchema properties) {
            this.schema = Objects.requireNonNull(properties, "properties");
            return this;
        }

        /**
         * Builds the kind.
         *
         * @return the kind
         */
        @NotNull
        @Contract("-> new")
        public TileDataKind build() {
            return new TileDataKind(this);
        }
    }
}
