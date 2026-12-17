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
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.module.api.LocalizedText;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What a layer means to an engine, as another module contributes it to {@link MapApi#LAYER_ROLES}: the layer sorted by
 * y, the collision, what is drawn above the player.
 *
 * <p>A role names the layer kinds it allows, how many layers of a map may have it, the names it recognizes a layer by,
 * and the properties such a layer has. A layer has a role when its class ({@link Layer#className()}) is the role's id,
 * or when its name equals one of the role's {@link #names()}, ignoring case; the class wins over a name. The file keeps
 * names and properties as they are, so a role never changes what Tiled sees. Its id is the contributor's id, a colon
 * and
 * its {@link #name()}.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=layerRole :
 * spec.contribute(MapApi.LAYER_ROLES, LayerRole.builder("ysort")
 *         .displayName(LocalizedText.of("Sorted by y", Map.of("de", "Nach y sortiert")))
 *         .layerKinds(LayerKind.OBJECTS)
 *         .maxPerMap(1)
 *         .names("YSort")
 *         .figures(FigureDepth.SORTED)
 *         .build());
 * }
 *
 * <h2>Figures</h2>
 * {@link Builder#figures(FigureDepth) figures(FigureDepth.SORTED)} says that the engine sorts its characters among the
 * objects of such a layer. A map shown with figures, such as a cutscene's actors, then draws them there: in front of
 * the ground, behind roofs. The browser finds such a layer by its class or name on every map;
 * {@link Builder#onMaps(Predicate)} does not narrow this.
 *
 * <h2>Built in</h2>
 * The Map module knows the role {@value #COLLISION}: layers named {@code collision} or of that class. Their objects,
 * their non-zero tile cells and their non-zero data cells block walkers. A contributed role that recognizes the same
 * name takes the layer over: names are matched against the contributed roles first, and only then against the
 * built-in one, so an engine module decides what its collision layer means. It does so only for the layer kinds it
 * allows and on the maps it accepts ({@link Builder#onMaps(Predicate)}); a layer of another kind, or on another map,
 * keeps the built-in role.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapApi#LAYER_ROLES
 */
public final class LayerRole {

    /**
     * The id of the built-in role of collision layers.
     */
    @NotNull
    public static final String COLLISION = "core.map:collision";

    /**
     * The built-in role of collision layers, as if the Map module contributed it with the name {@code collision}.
     */
    @NotNull
    public static final LayerRole COLLISION_ROLE = builder("collision")
            .displayName(LocalizedText.of("Collision", Map.of("de", "Kollision", "ja", "当たり判定")))
            .names("collision")
            .build();

    /**
     * The role's name.
     */
    @NotNull
    private final String name;

    /**
     * The name people see.
     */
    @NotNull
    private final LocalizedText displayName;

    /**
     * The layer kinds allowed.
     */
    @NotNull
    @Unmodifiable
    private final List<LayerKind> layerKinds;

    /**
     * The most layers of a map with the role, or 0 for any number.
     */
    private final int maxPerMap;

    /**
     * The names a layer is recognized by.
     */
    @NotNull
    @Unmodifiable
    private final List<String> names;

    /**
     * The properties of a layer with the role.
     */
    @NotNull
    private final PropertySchema schema;

    /**
     * The maps on which the role recognizes layers by their names.
     */
    @NotNull
    private final Predicate<MapHead> maps;

    /**
     * How figures stand in a layer with the role.
     */
    @NotNull
    private final FigureDepth figures;

    /**
     * Creates a role from a builder.
     *
     * @param builder the builder
     */
    private LayerRole(@NotNull final Builder builder) {
        this.name = builder.name;
        this.displayName = builder.displayName == null ? LocalizedText.of(builder.name) : builder.displayName;
        this.layerKinds = List.copyOf(builder.layerKinds);
        this.maxPerMap = builder.maxPerMap;
        this.names = List.copyOf(builder.names);
        this.schema = builder.schema;
        this.maps = builder.maps;
        this.figures = builder.figures;
    }

    /**
     * Starts a role.
     *
     * @param name the role's name, 1 to 48 lower-case letters, digits and single inner hyphens, starting with a letter
     * @return the builder
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name breaks the rule
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder builder(@NotNull final String name) {
        return new Builder(Describe.name("layer role", Objects.requireNonNull(name, "name")));
    }

    /**
     * Tells whether a layer has a role.
     *
     * @param roleId the role's id
     * @param role   the role
     * @param layer  the layer
     * @return {@code true} if the layer's class is the id, or its name is one of the role's names ignoring case
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean recognizes(@NotNull final String roleId,
                                     @NotNull final LayerRole role,
                                     @NotNull final Layer layer) {
        Objects.requireNonNull(roleId, "roleId");
        Objects.requireNonNull(role, "role");
        if (Objects.requireNonNull(layer, "layer").className().equals(roleId)) {
            return true;
        }
        final String lower = layer.name().strip().toLowerCase(Locale.ROOT);
        return role.names.stream().anyMatch(candidate -> candidate.toLowerCase(Locale.ROOT).equals(lower));
    }

    /**
     * Returns the role's name.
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
     * @return the display name; the role's name unless one was given
     */
    @NotNull
    public LocalizedText displayName() {
        return this.displayName;
    }

    /**
     * Returns the layer kinds a layer with the role may have.
     *
     * @return the kinds; every kind unless some were given
     */
    @NotNull
    @Unmodifiable
    public List<LayerKind> layerKinds() {
        return this.layerKinds;
    }

    /**
     * Returns the most layers of one map that may have the role.
     *
     * @return the count, or 0 for any number
     */
    public int maxPerMap() {
        return this.maxPerMap;
    }

    /**
     * Returns the names a layer is recognized by, compared ignoring case.
     *
     * @return the names
     */
    @NotNull
    @Unmodifiable
    public List<String> names() {
        return this.names;
    }

    /**
     * Returns the properties of a layer with the role.
     *
     * @return the schema; {@link PropertySchema#EMPTY} unless one was given
     */
    @NotNull
    public PropertySchema schema() {
        return this.schema;
    }

    /**
     * Tells whether the role recognizes layers by name on a map, and so whether it may take a layer over from the
     * built-in collision role there.
     *
     * <p>A layer whose class is the role's id has the role on every map; names count only on the maps the role
     * accepts, and only for the layer kinds it allows.
     *
     * @param head the map's head
     * @return {@code true} if the role's names count on the map; on every map unless the role was limited with
     *         {@link Builder#onMaps(Predicate)}
     * @throws NullPointerException if {@code head} is {@code null}
     */
    public boolean recognizesNamesOn(@NotNull final MapHead head) {
        return this.maps.test(Objects.requireNonNull(head, "head"));
    }

    /**
     * Returns how figures, such as a cutscene's actors, stand in a layer with the role.
     *
     * <p>{@link FigureDepth#SORTED} concerns the object layers with the role only; a layer of another kind that the
     * role allows as well stays flat.
     *
     * @return the depth; {@link FigureDepth#FLAT} unless one was given
     */
    @NotNull
    public FigureDepth figures() {
        return this.figures;
    }

    /**
     * Describes the role for the browser.
     *
     * <p>The description is {@code {"name", "displayName", "layerKinds", "maxPerMap", "names", "schema"}}; the layer
     * kinds are in lower case, {@code maxPerMap} is 0 for any number. A role figures are sorted in also has
     * {@code "figures": "sorted"}; any other has no such field.
     *
     * @return the description
     */
    @NotNull
    public ObjectNode describe() {
        final ObjectNode node = Describe.NODES.objectNode();
        node.put("name", this.name);
        node.set("displayName", Describe.text(this.displayName));
        node.set("layerKinds", Describe.layerKinds(this.layerKinds));
        node.put("maxPerMap", this.maxPerMap);
        final ArrayNode recognized = node.putArray("names");
        this.names.forEach(recognized::add);
        node.set("schema", Describe.schema(this.schema));
        if (this.figures == FigureDepth.SORTED) {
            node.put("figures", "sorted");
        }
        return node;
    }

    /**
     * Names the role.
     *
     * @return for example {@code LayerRole[ysort]}
     */
    @NotNull
    @Override
    public String toString() {
        return "LayerRole[" + this.name + "]";
    }

    /**
     * Collects a role's attributes.
     *
     * <p>Instances are not thread-safe; use one per role.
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
         * The layer kinds.
         */
        @NotNull
        private Set<LayerKind> layerKinds = EnumSet.allOf(LayerKind.class);

        /**
         * The most layers per map.
         */
        private int maxPerMap;

        /**
         * The names.
         */
        @NotNull
        private final List<String> names = new ArrayList<>();

        /**
         * The schema.
         */
        @NotNull
        private PropertySchema schema = PropertySchema.EMPTY;

        /**
         * The maps on which the role's names count.
         */
        @NotNull
        private Predicate<MapHead> maps = head -> true;

        /**
         * How figures stand in a layer with the role.
         */
        @NotNull
        private FigureDepth figures = FigureDepth.FLAT;

        /**
         * Starts a role.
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
         * Sets the layer kinds a layer with the role may have.
         *
         * @param kinds the kinds, at least one
         * @return this builder
         * @throws NullPointerException if {@code kinds} or one of them is {@code null}
         * @throws IllegalArgumentException if no kind is given
         */
        @NotNull
        @Contract("_ -> this")
        public Builder layerKinds(@NotNull final LayerKind... kinds) {
            if (Objects.requireNonNull(kinds, "kinds").length == 0) {
                throw new IllegalArgumentException("A layer role allows at least one layer kind");
            }
            final Set<LayerKind> set = EnumSet.noneOf(LayerKind.class);
            for (final LayerKind kind : kinds) {
                set.add(Objects.requireNonNull(kind, "kind"));
            }
            this.layerKinds = set;
            return this;
        }

        /**
         * Sets the most layers of one map that may have the role.
         *
         * @param most the count, at least 1
         * @return this builder
         * @throws IllegalArgumentException if the count is below 1
         */
        @NotNull
        @Contract("_ -> this")
        public Builder maxPerMap(final int most) {
            if (most < 1) {
                throw new IllegalArgumentException("A map may have at least 1 layer of a role; leave the maximum out "
                        + "for any number");
            }
            this.maxPerMap = most;
            return this;
        }

        /**
         * Adds names a layer is recognized by.
         *
         * @param layerNames the names, compared ignoring case; not blank
         * @return this builder
         * @throws NullPointerException if {@code layerNames} or one of them is {@code null}
         * @throws IllegalArgumentException if a name is blank
         */
        @NotNull
        @Contract("_ -> this")
        public Builder names(@NotNull final String... layerNames) {
            for (final String layerName : Objects.requireNonNull(layerNames, "layerNames")) {
                if (Objects.requireNonNull(layerName, "layerName").isBlank()) {
                    throw new IllegalArgumentException("A layer role recognizes layers by names that are not blank");
                }
                this.names.add(layerName.strip());
            }
            return this;
        }

        /**
         * Sets the properties of a layer with the role.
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
         * Limits the maps on which the role recognizes layers by name, such as the maps of one engine.
         *
         * <p>On other maps a layer has the role only when its class is the role's id, so a project's other maps
         * keep the built-in collision role for a layer named {@code collision}. The test runs for every question
         * about a layer's role and must be quick, stateless and never throw.
         *
         * @param test which maps the names count on, by their head
         * @return this builder
         * @throws NullPointerException if {@code test} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder onMaps(@NotNull final Predicate<MapHead> test) {
            this.maps = Objects.requireNonNull(test, "test");
            return this;
        }

        /**
         * Says how figures, such as a cutscene's actors, stand in a layer with the role.
         *
         * @param depth {@link FigureDepth#SORTED} when the engine sorts its characters among the layer's objects;
         *              {@link FigureDepth#FLAT}, the default, when it does not
         * @return this builder
         * @throws NullPointerException if {@code depth} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder figures(@NotNull final FigureDepth depth) {
            this.figures = Objects.requireNonNull(depth, "depth");
            return this;
        }

        /**
         * Builds the role.
         *
         * @return the role
         * @throws IllegalArgumentException if figures are sorted in layers with the role, but it allows no object
         *                                  layers
         */
        @NotNull
        @Contract("-> new")
        public LayerRole build() {
            if (this.figures == FigureDepth.SORTED && !this.layerKinds.contains(LayerKind.OBJECTS)) {
                throw new IllegalArgumentException("Figures are sorted among objects, but the layer role " + this.name
                        + " allows no object layers");
            }
            return new LayerRole(this);
        }
    }
}
