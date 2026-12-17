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
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.module.api.LocalizedText;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The typed properties of maps, layers, tilesets or tiles, as another module contributes them to
 * {@link MapApi#PROPERTY_CONTRACTS}: an engine's map settings, a layer role's options.
 *
 * <p>A contract names where it applies and its {@link PropertySchema}. The inspector groups its fields under
 * {@link #group()}; {@link Maps#problems(String)} checks the properties of every place it applies to. Several contracts
 * may apply to one place; each is checked on its own, so a closed schema reports the properties the other contracts
 * define.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=propertyContract :
 * spec.contribute(MapApi.PROPERTY_CONTRACTS, PropertyContract.forLayers(PropertySchema.builder()
 *                 .bool("sort-by-y").defaultValue(true)
 *                 .build())
 *         .roles("acme.engine:ysort")
 *         .group(LocalizedText.of("Sorting"))
 *         .build());
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapApi#PROPERTY_CONTRACTS
 */
public final class PropertyContract {

    /**
     * Where the contract applies.
     */
    @NotNull
    private final Target target;

    /**
     * The layer roles it is limited to.
     */
    @NotNull
    @Unmodifiable
    private final List<String> roles;

    /**
     * The layer kinds it is limited to.
     */
    @NotNull
    @Unmodifiable
    private final List<LayerKind> layerKinds;

    /**
     * The group label, if any.
     */
    @Nullable
    private final LocalizedText group;

    /**
     * The schema.
     */
    @NotNull
    private final PropertySchema schema;

    /**
     * Creates a contract from a builder.
     *
     * @param builder the builder
     */
    private PropertyContract(@NotNull final Builder builder) {
        this.target = builder.target;
        this.roles = List.copyOf(builder.roles);
        this.layerKinds = List.copyOf(builder.layerKinds);
        this.group = builder.group;
        this.schema = builder.schema;
    }

    /**
     * Starts a contract of the map's own properties.
     *
     * @param schema the schema
     * @return the builder
     * @throws NullPointerException if {@code schema} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder forMap(@NotNull final PropertySchema schema) {
        return new Builder(Target.MAP, schema);
    }

    /**
     * Starts a contract of layers' properties; without {@link Builder#roles} and {@link Builder#layerKinds} it applies
     * to every layer.
     *
     * @param schema the schema
     * @return the builder
     * @throws NullPointerException if {@code schema} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder forLayers(@NotNull final PropertySchema schema) {
        return new Builder(Target.LAYER, schema);
    }

    /**
     * Starts a contract of tilesets' properties.
     *
     * @param schema the schema
     * @return the builder
     * @throws NullPointerException if {@code schema} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder forTilesets(@NotNull final PropertySchema schema) {
        return new Builder(Target.TILESET, schema);
    }

    /**
     * Starts a contract of tiles' properties.
     *
     * @param schema the schema
     * @return the builder
     * @throws NullPointerException if {@code schema} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder forTiles(@NotNull final PropertySchema schema) {
        return new Builder(Target.TILE, schema);
    }

    /**
     * Returns where the contract applies.
     *
     * @return the target
     */
    @NotNull
    public Target target() {
        return this.target;
    }

    /**
     * Returns the layer roles a layer contract is limited to.
     *
     * @return the roles' ids; empty for any role, or none
     */
    @NotNull
    @Unmodifiable
    public List<String> roles() {
        return this.roles;
    }

    /**
     * Returns the layer kinds a layer contract is limited to.
     *
     * @return the kinds; empty for any kind
     */
    @NotNull
    @Unmodifiable
    public List<LayerKind> layerKinds() {
        return this.layerKinds;
    }

    /**
     * Returns the label the inspector groups the fields under.
     *
     * @return the label, or empty to show them without a group
     */
    @NotNull
    public Optional<LocalizedText> group() {
        return Optional.ofNullable(this.group);
    }

    /**
     * Returns the schema.
     *
     * @return the schema
     */
    @NotNull
    public PropertySchema schema() {
        return this.schema;
    }

    /**
     * Tells whether a layer contract applies to a layer.
     *
     * @param kind the layer's kind
     * @param role the id of the layer's role, or empty if it has none
     * @return {@code true} if the contract is a layer contract whose kinds and roles admit the layer
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean appliesToLayer(@NotNull final LayerKind kind, @NotNull final Optional<String> role) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(role, "role");
        return this.target == Target.LAYER && (this.layerKinds.isEmpty() || this.layerKinds.contains(kind))
                && (this.roles.isEmpty() || role.filter(this.roles::contains).isPresent());
    }

    /**
     * Describes the contract for the browser.
     *
     * <p>The description is {@code {"target", "schema"}} with {@code "roles"} and {@code "layerKinds"} when the
     * contract names some, and {@code "group"}, a localized text, when it has one; the target and the layer kinds are
     * in
     * lower case.
     *
     * @return the description
     */
    @NotNull
    public ObjectNode describe() {
        final ObjectNode node = Describe.NODES.objectNode();
        node.put("target", this.target.name().toLowerCase(Locale.ROOT));
        if (!this.roles.isEmpty()) {
            final ArrayNode names = node.putArray("roles");
            this.roles.forEach(names::add);
        }
        if (!this.layerKinds.isEmpty()) {
            node.set("layerKinds", Describe.layerKinds(this.layerKinds));
        }
        if (this.group != null) {
            node.set("group", Describe.text(this.group));
        }
        node.set("schema", Describe.schema(this.schema));
        return node;
    }

    /**
     * Names the target and the fields.
     *
     * @return for example {@code PropertyContract[layer PropertySchema[sort-by-y]]}
     */
    @NotNull
    @Override
    public String toString() {
        return "PropertyContract[" + this.target.name().toLowerCase(Locale.ROOT) + " " + this.schema + "]";
    }

    /**
     * Where a contract applies.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Target {

        /**
         * The map's own properties.
         */
        MAP,

        /**
         * Layers' properties.
         */
        LAYER,

        /**
         * Tilesets' properties.
         */
        TILESET,

        /**
         * Tiles' properties.
         */
        TILE
    }

    /**
     * Collects a contract's attributes.
     *
     * <p>Instances are not thread-safe; use one per contract.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Where it applies.
         */
        @NotNull
        private final Target target;

        /**
         * The schema.
         */
        @NotNull
        private final PropertySchema schema;

        /**
         * The roles.
         */
        @NotNull
        private final List<String> roles = new ArrayList<>();

        /**
         * The layer kinds.
         */
        @NotNull
        private final Set<LayerKind> layerKinds = EnumSet.noneOf(LayerKind.class);

        /**
         * The group, if any.
         */
        @Nullable
        private LocalizedText group;

        /**
         * Starts a contract.
         *
         * @param target where it applies
         * @param schema the schema
         */
        private Builder(@NotNull final Target target, @NotNull final PropertySchema schema) {
            this.target = target;
            this.schema = Objects.requireNonNull(schema, "schema");
        }

        /**
         * Limits a layer contract to layers of some roles.
         *
         * @param roleIds the roles' ids, such as {@code acme.engine:ysort}
         * @return this builder
         * @throws NullPointerException if {@code roleIds} or one of them is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder roles(@NotNull final String... roleIds) {
            for (final String role : Objects.requireNonNull(roleIds, "roleIds")) {
                this.roles.add(Objects.requireNonNull(role, "role"));
            }
            return this;
        }

        /**
         * Limits a layer contract to layers of some kinds.
         *
         * @param kinds the kinds
         * @return this builder
         * @throws NullPointerException if {@code kinds} or one of them is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder layerKinds(@NotNull final LayerKind... kinds) {
            for (final LayerKind kind : Objects.requireNonNull(kinds, "kinds")) {
                this.layerKinds.add(Objects.requireNonNull(kind, "kind"));
            }
            return this;
        }

        /**
         * Sets the label the inspector groups the fields under.
         *
         * @param label the label
         * @return this builder
         * @throws NullPointerException if {@code label} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder group(@NotNull final LocalizedText label) {
            this.group = Objects.requireNonNull(label, "label");
            return this;
        }

        /**
         * Builds the contract.
         *
         * @return the contract
         * @throws IllegalArgumentException if roles or layer kinds are named for a contract that is not about layers
         */
        @NotNull
        @Contract("-> new")
        public PropertyContract build() {
            if (this.target != Target.LAYER && (!this.roles.isEmpty() || !this.layerKinds.isEmpty())) {
                throw new IllegalArgumentException("Only a layer contract is limited to roles and layer kinds");
            }
            return new PropertyContract(this);
        }
    }
}
