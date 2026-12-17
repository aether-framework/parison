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
package de.splatgames.parison.glazz2d.contract;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The map contract of the engine's game: every map property the game reads with its type, the properties of its
 * special layers, and the object kinds of its lights, forage, ambient life and activities with their shapes and
 * required properties.
 *
 * <p>The contract is a data file of the module, {@code contract.json}, generated once from the game's own contract
 * definition; the module's checks read it. Types are Tiled's ({@code string}, {@code int},
 * {@code float}, {@code bool}, {@code color}, {@code object}) and {@code vec3}, a string of three numbers separated by
 * commas.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param map              the required map properties
 * @param mapOptional      the optional map properties, checked when present
 * @param groups           the required properties of layers, by layer name
 * @param ambient          the required properties of the ambient layer
 * @param critterKeys      the rules each critter behavior needs, by behavior; {@code _resident} for every resident
 * @param resident         the behaviors of resident critters
 * @param critterTypes     the type of each critter rule
 * @param lights           the light kinds by type
 * @param steamRules       the type of each rule of a steam style
 * @param steamSources     the sources steam may name
 * @param steamShapes      the shapes a steam style allows, by style; a point for every other style
 * @param forage           the forage kinds by type
 * @param forageSeasons    the seasons forage and activities may name
 * @param ambientPoints    the required properties of the ambient points, by type
 * @param ambientOptional  the optional properties of the ambient points, by type
 * @param critterZone      the kind of a critter's zone
 * @param critterGrounds   the grounds a critter zone may have
 * @param critterSprites   the image names of moving critters
 * @param activity         the kind of an activity point of interest
 * @param activityOptional the optional properties of an activity
 * @param activityModes    the modes of an activity
 * @author Erik Pförtner
 * @since 0.1.0
 */
record MapContract(@NotNull @Unmodifiable List<Prop> map,
                   @NotNull @Unmodifiable List<Prop> mapOptional,
                   @NotNull @Unmodifiable List<GroupProp> groups,
                   @NotNull @Unmodifiable List<Prop> ambient,
                   @NotNull @Unmodifiable Map<String, List<String>> critterKeys,
                   @NotNull @Unmodifiable Set<String> resident,
                   @NotNull @Unmodifiable Map<String, String> critterTypes,
                   @NotNull @Unmodifiable Map<String, Kind> lights,
                   @NotNull @Unmodifiable Map<String, String> steamRules,
                   @NotNull @Unmodifiable Set<String> steamSources,
                   @NotNull @Unmodifiable Map<String, List<String>> steamShapes,
                   @NotNull @Unmodifiable Map<String, Kind> forage,
                   @NotNull @Unmodifiable List<String> forageSeasons,
                   @NotNull @Unmodifiable Map<String, List<Prop>> ambientPoints,
                   @NotNull @Unmodifiable Map<String, List<Prop>> ambientOptional,
                   @NotNull Kind critterZone,
                   @NotNull @Unmodifiable Set<String> critterGrounds,
                   @NotNull @Unmodifiable Set<String> critterSprites,
                   @NotNull Kind activity,
                   @NotNull @Unmodifiable List<Prop> activityOptional,
                   @NotNull @Unmodifiable Set<String> activityModes) {

    /**
     * The contract the module ships, read once.
     */
    @NotNull
    static final MapContract SHIPPED = read();

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    MapContract {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(critterZone, "critterZone");
        Objects.requireNonNull(activity, "activity");
    }

    /**
     * Returns the names of every map property the contract knows, required or optional.
     *
     * @return the names
     */
    @NotNull
    Set<String> knownMapProperties() {
        final Set<String> known = new LinkedHashSet<>();
        this.map.forEach(prop -> known.add(prop.name()));
        this.mapOptional.forEach(prop -> known.add(prop.name()));
        return known;
    }

    /**
     * Reads the shipped contract.
     *
     * @return the contract
     * @throws UncheckedIOException if the data file cannot be read
     * @throws IllegalStateException if the data file is missing
     */
    @NotNull
    private static MapContract read() {
        try (InputStream in = MapContract.class.getResourceAsStream("contract.json")) {
            if (in == null) {
                throw new IllegalStateException("The module's contract.json is missing");
            }
            return parse(JsonMapper.builder().build().readTree(in));
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Builds a contract from its data file's JSON.
     *
     * @param root the JSON
     * @return the contract
     */
    @NotNull
    static MapContract parse(@NotNull final JsonNode root) {
        final Map<String, List<String>> keys = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> entry : root.path("critterKeys").properties()) {
            keys.put(entry.getKey(), strings(entry.getValue()));
        }
        final Map<String, List<String>> shapes = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> entry : root.path("steamShape").properties()) {
            shapes.put(entry.getKey(), strings(entry.getValue()));
        }
        return new MapContract(props(root.path("map")), props(root.path("mapOptional")), groups(root.path("groups")),
                props(root.path("ambient")), Collections.unmodifiableMap(keys),
                Set.copyOf(strings(root.path("resident"))), texts(root.path("critterTypes")),
                kinds(root.path("lights")), texts(root.path("steamRules")),
                Set.copyOf(strings(root.path("steamSources"))), Collections.unmodifiableMap(shapes),
                kinds(root.path("forage")), strings(root.path("forageSeasons")), propsBy(root.path("ambientPoints")),
                propsBy(root.path("ambientOptional")), kind(root.path("critterZone")),
                Set.copyOf(strings(root.path("critterGrounds"))), Set.copyOf(strings(root.path("critterSprites"))),
                kind(root.path("activity")), props(root.path("activityOptional")),
                Set.copyOf(strings(root.path("activityModes"))));
    }

    /**
     * Reads a list of properties.
     *
     * @param node the JSON array
     * @return the properties
     */
    @NotNull
    private static List<Prop> props(@NotNull final JsonNode node) {
        final List<Prop> props = new ArrayList<>();
        for (final JsonNode item : node) {
            props.add(new Prop(item.path("name").asString(), item.path("type").asString(),
                    item.has("value") ? item.path("value").asString() : null));
        }
        return List.copyOf(props);
    }

    /**
     * Reads lists of properties by key.
     *
     * @param node the JSON object
     * @return the lists by key, in file order
     */
    @NotNull
    private static Map<String, List<Prop>> propsBy(@NotNull final JsonNode node) {
        final Map<String, List<Prop>> lists = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> entry : node.properties()) {
            lists.put(entry.getKey(), props(entry.getValue()));
        }
        return Collections.unmodifiableMap(lists);
    }

    /**
     * Reads the layer properties.
     *
     * @param node the JSON array
     * @return the properties
     */
    @NotNull
    private static List<GroupProp> groups(@NotNull final JsonNode node) {
        final List<GroupProp> groups = new ArrayList<>();
        for (final JsonNode item : node) {
            groups.add(new GroupProp(item.path("layer").asString(), new Prop(item.path("name").asString(),
                    item.path("type").asString(), item.path("value").asString())));
        }
        return List.copyOf(groups);
    }

    /**
     * Reads kinds by type.
     *
     * @param node the JSON object
     * @return the kinds by type, in file order
     */
    @NotNull
    private static Map<String, Kind> kinds(@NotNull final JsonNode node) {
        final Map<String, Kind> kinds = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> entry : node.properties()) {
            kinds.put(entry.getKey(), new Kind(entry.getKey(), entry.getValue().path("shape").asString(),
                    props(entry.getValue().path("required"))));
        }
        return Collections.unmodifiableMap(kinds);
    }

    /**
     * Reads one kind that names itself.
     *
     * @param node the JSON object
     * @return the kind
     */
    @NotNull
    private static Kind kind(@NotNull final JsonNode node) {
        return new Kind(node.path("kind").asString(), node.path("shape").asString(), props(node.path("required")));
    }

    /**
     * Reads a JSON array of strings.
     *
     * @param node the array
     * @return the strings
     */
    @NotNull
    private static List<String> strings(@NotNull final JsonNode node) {
        final List<String> strings = new ArrayList<>();
        for (final JsonNode item : node) {
            strings.add(item.asString());
        }
        return List.copyOf(strings);
    }

    /**
     * Reads a JSON object of strings.
     *
     * @param node the object
     * @return the strings by key, in file order
     */
    @NotNull
    private static Map<String, String> texts(@NotNull final JsonNode node) {
        final Map<String, String> texts = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> entry : node.properties()) {
            texts.put(entry.getKey(), entry.getValue().asString());
        }
        return Collections.unmodifiableMap(texts);
    }

    /**
     * A property of the contract: its name, its type, and the value the game's map holds by default.
     *
     * @param name  the property's name
     * @param type  its type, a Tiled type or {@code vec3}
     * @param value its default value as text, or {@code null} where the contract names none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Prop(@NotNull String name, @NotNull String type, @Nullable String value) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if the name or the type is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Prop {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(type, "type");
        }

        /**
         * Returns the type Tiled stores the property as.
         *
         * @return {@code string} for strings and vectors, the type itself otherwise
         */
        @NotNull
        String tiledType() {
            return this.type.equals("vec3") ? "string" : this.type;
        }
    }

    /**
     * A property a layer of a name must have.
     *
     * @param layer the layer's name
     * @param prop  the property
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record GroupProp(@NotNull String layer, @NotNull Prop prop) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        GroupProp {
            Objects.requireNonNull(layer, "layer");
            Objects.requireNonNull(prop, "prop");
        }
    }

    /**
     * An object kind of the contract: its type, its shape and its required properties.
     *
     * @param type     the object's class, such as {@code lamp}
     * @param shape    the shape in the contract's words: {@code Punkt}, {@code Rechteck}, {@code Ellipse},
     *                 {@code Polygon} or {@code Punkt oder Ellipse}
     * @param required the required properties
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Kind(@NotNull String type, @NotNull String shape, @NotNull @Unmodifiable List<Prop> required) {

        /**
         * Checks and copies the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Kind {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(shape, "shape");
            required = List.copyOf(required);
        }
    }
}
