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
package de.splatgames.parison.glazz2d;

import de.splatgames.parison.glazz2d.contract.ContractChecks;
import de.splatgames.parison.map.api.extension.FigureDepth;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.LocalizedText;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The layer roles of the Glazz2D engine: what each layer of a map means to the game, recognized by the layer names the
 * engine reads.
 *
 * <p>The engine finds its layers by name, so the roles recognize those names, on the engine's maps only (see
 * {@link #isEngineMap(MapHead)}) and for the layer kinds each role reads; a layer whose class is a role's id has the
 * role whatever its name and map. Names and properties stay as they are in the file.
 *
 * <ul>
 *   <li>{@code collision}: the solid ground, as rectangles on an object layer or as pixels on a data layer.</li>
 *   <li>{@code season-collision}: what is solid in one season only, on top of the collision; its {@code season}
 *       property names the season.</li>
 *   <li>{@code ambient}: the zones and points of ambient life; its rectangles are clipped at chunk lines.</li>
 *   <li>{@code ysort}: the sprites sorted by y with the player.</li>
 *   <li>{@code shown-in-dark}: layers shown only after dusk, with {@code show_from_dark} and
 *       {@code show_until_tod}.</li>
 *   <li>{@code season-layer}: layers shown in one season only, with {@code season}.</li>
 *   <li>{@code poi}, {@code npc-spots}, {@code lights}, {@code forage} and {@code cutscene-triggers}: the object layers
 *       of points of interest, NPC places, lights, forage and cutscene triggers.</li>
 * </ul>
 *
 * <p>All members are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Glazz2dRoles {

    /**
     * The name of the collision role.
     */
    @NotNull
    public static final String COLLISION = "collision";

    /**
     * The name of the season collision role.
     */
    @NotNull
    public static final String SEASON_COLLISION = "season-collision";

    /**
     * The name of the ambient role.
     */
    @NotNull
    public static final String AMBIENT = "ambient";

    /**
     * The name of the role of sprites sorted by y.
     */
    @NotNull
    static final String YSORT = "ysort";

    /**
     * The name of the role of layers shown in the dark.
     */
    @NotNull
    static final String SHOWN_IN_DARK = "shown-in-dark";

    /**
     * The name of the role of layers shown in one season.
     */
    @NotNull
    static final String SEASON_LAYER = "season-layer";

    /**
     * The name of the role of points of interest.
     */
    @NotNull
    static final String POI = "poi";

    /**
     * The name of the role of NPC places.
     */
    @NotNull
    static final String NPC_SPOTS = "npc-spots";

    /**
     * The name of the role of lights.
     */
    @NotNull
    static final String LIGHTS = "lights";

    /**
     * The name of the role of forage.
     */
    @NotNull
    static final String FORAGE = "forage";

    /**
     * The name of the role of cutscene triggers.
     */
    @NotNull
    static final String CUTSCENE_TRIGGERS = "cutscene-triggers";

    /**
     * The class that makes a map one of the engine's, for a map without the contract's properties.
     */
    @NotNull
    static final String MAP_CLASS = "core.glazz2d:map";

    /**
     * The property that names a layer's season.
     */
    @NotNull
    public static final String SEASON_PROPERTY = "season";

    /**
     * The roles by name, in the order they are contributed.
     */
    @NotNull
    @Unmodifiable
    static final Map<String, LayerRole> ROLES = roles();

    /**
     * Not instantiated.
     */
    private Glazz2dRoles() {
    }

    /**
     * Returns the id of one of the module's roles.
     *
     * @param name the role's name, such as {@value #COLLISION}
     * @return the id, such as {@code core.glazz2d:collision}
     */
    @NotNull
    public static String id(@NotNull final String name) {
        return Glazz2dModule.ID.value() + ":" + Objects.requireNonNull(name, "name");
    }

    /**
     * Tells whether a map is one of the engine's: orthogonal, and either carrying the contract's map property
     * {@code env.tod.stops} or of the class {@value #MAP_CLASS}. An infinite map counts as well, since its world
     * covers the part that holds something.
     *
     * <p>Only on such maps do the roles recognize layers by name, so a project's other maps, an isometric test map or
     * an interior with its own properties, keep the Map module's built-in collision for a layer named
     * {@code collision}.
     *
     * @param head the map's head
     * @return {@code true} for an engine map
     */
    static boolean isEngineMap(@NotNull final MapHead head) {
        if (!"orthogonal".equals(head.orientation())) {
            return false;
        }
        if (head.className().equals(MAP_CLASS)) {
            return true;
        }
        for (final Property property : head.properties()) {
            if (property.name().equals(ContractChecks.MARKER)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns which of the module's roles a layer of a map has: the role whose id is the layer's class, else, on an
     * engine map ({@link #isEngineMap(MapHead)}), the first that allows the layer's kind and whose names hold its
     * name.
     *
     * @param head  the map's head
     * @param layer the layer
     * @return the role's name, or empty
     */
    @NotNull
    public static Optional<String> roleOf(@NotNull final MapHead head, @NotNull final Layer layer) {
        return roleOf(head, layer, false);
    }

    /**
     * Returns which of the module's roles a layer has, by its names on every map when asked to.
     *
     * <p>The world export asks this way: choosing the engine's world for a map says that the map is one of the
     * engine's, and the engine's own tools find its layers by name whatever the map's properties.
     *
     * @param head   the map's head
     * @param layer  the layer
     * @param anyMap whether names count on every map, not only on engine maps
     * @return the role's name, or empty
     */
    @NotNull
    public static Optional<String> roleOf(@NotNull final MapHead head, @NotNull final Layer layer,
                                          final boolean anyMap) {
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(layer, "layer");
        for (final Map.Entry<String, LayerRole> role : ROLES.entrySet()) {
            if (layer.className().equals(id(role.getKey()))) {
                return Optional.of(role.getKey());
            }
        }
        if (!anyMap && !isEngineMap(head)) {
            return Optional.empty();
        }
        for (final Map.Entry<String, LayerRole> role : ROLES.entrySet()) {
            if (role.getValue().layerKinds().contains(layer.kind())
                    && LayerRole.recognizes(id(role.getKey()), role.getValue(), layer)) {
                return Optional.of(role.getKey());
            }
        }
        return Optional.empty();
    }

    /**
     * Returns one of the module's roles by its name.
     *
     * @param name the role's name, such as {@value #COLLISION}
     * @return the role, or empty if the module has no role of that name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public static Optional<LayerRole> role(@NotNull final String name) {
        return Optional.ofNullable(ROLES.get(Objects.requireNonNull(name, "name")));
    }

    /**
     * Returns the names of the module's roles, in the order they are contributed.
     *
     * @return the names
     */
    @NotNull
    @Unmodifiable
    public static List<String> names() {
        return List.copyOf(ROLES.keySet());
    }

    /**
     * Tells whether a map is one of the engine's, as {@link #isEngineMap(MapHead)} decides it, for code outside the
     * package that explains a map's roles.
     *
     * @param head the map's head
     * @return {@code true} for an engine map
     * @throws NullPointerException if {@code head} is {@code null}
     */
    public static boolean engineMap(@NotNull final MapHead head) {
        return isEngineMap(Objects.requireNonNull(head, "head"));
    }

    /**
     * Returns the layers of a map with a role, in the map's order, groups included.
     *
     * @param map  the map
     * @param role the role's name
     * @return the layers
     */
    @NotNull
    @Unmodifiable
    static List<Layer> layers(@NotNull final TileMap map, @NotNull final String role) {
        final List<Layer> found = new ArrayList<>();
        for (final Layer layer : map.head().allLayers()) {
            if (roleOf(map.head(), layer).filter(role::equals).isPresent()) {
                found.add(layer);
            }
        }
        return List.copyOf(found);
    }

    /**
     * Returns the season a layer is bound to by its {@code season} property.
     *
     * @param layer the layer
     * @return the season, or empty if the layer names none
     */
    @NotNull
    public static Optional<String> seasonOf(@NotNull final Layer layer) {
        for (final Property property : layer.properties()) {
            if (property.name().equals(SEASON_PROPERTY) && !property.value().isEmpty()) {
                return Optional.of(property.value());
            }
        }
        return Optional.empty();
    }

    /**
     * Builds the roles.
     *
     * @return the roles by name
     */
    @NotNull
    @Unmodifiable
    private static Map<String, LayerRole> roles() {
        final Map<String, LayerRole> roles = new LinkedHashMap<>();
        roles.put(COLLISION, LayerRole.builder(COLLISION)
                .onMaps(Glazz2dRoles::isEngineMap)
                .displayName(text("Collision", "Kollision", "当たり判定"))
                .layerKinds(LayerKind.OBJECTS, LayerKind.DATA)
                .names("Collision")
                .build());
        roles.put(SEASON_COLLISION, LayerRole.builder(SEASON_COLLISION)
                .onMaps(Glazz2dRoles::isEngineMap)
                .displayName(text("Collision in one season", "Kollision einer Jahreszeit", "季節ごとの当たり判定"))
                .layerKinds(LayerKind.OBJECTS, LayerKind.DATA)
                .names("Collision Spring", "Collision Summer", "Collision Fall", "Collision Winter")
                .schema(PropertySchema.builder()
                        .text(SEASON_PROPERTY).required()
                        .build())
                .build());
        roles.put(AMBIENT, LayerRole.builder(AMBIENT)
                .onMaps(Glazz2dRoles::isEngineMap)
                .displayName(text("Ambient life", "Umgebungsleben", "環境の生き物"))
                .layerKinds(LayerKind.OBJECTS)
                .maxPerMap(1)
                .names("Ambient")
                .build());
        roles.put(YSORT, LayerRole.builder(YSORT)
                .onMaps(Glazz2dRoles::isEngineMap)
                .displayName(text("Sorted with the player", "Mit dem Spieler sortiert", "プレイヤーと並べ替え"))
                .layerKinds(LayerKind.OBJECTS)
                .names("YSort")
                .figures(FigureDepth.SORTED)
                .schema(PropertySchema.builder()
                        .bool("ysort").defaultValue(true)
                        .build())
                .build());
        roles.put(SHOWN_IN_DARK, LayerRole.builder(SHOWN_IN_DARK)
                .onMaps(Glazz2dRoles::isEngineMap)
                .displayName(text("Shown in the dark", "Im Dunkeln sichtbar", "暗い時に表示"))
                .layerKinds(LayerKind.OBJECTS, LayerKind.TILES)
                .names("YSort Lanterns On", "Lanterns Turned On")
                .figures(FigureDepth.SORTED)
                .schema(PropertySchema.builder()
                        .number("show_from_dark").range(0, 1).defaultValue(0.5)
                        .number("show_until_tod").range(0, 1).defaultValue(0.28)
                        .build())
                .build());
        roles.put(SEASON_LAYER, LayerRole.builder(SEASON_LAYER)
                .onMaps(Glazz2dRoles::isEngineMap)
                .displayName(text("Shown in one season", "In einer Jahreszeit sichtbar", "季節限定の表示"))
                .layerKinds(LayerKind.OBJECTS, LayerKind.TILES)
                .names("Season Spring", "Season Summer", "Season Fall", "Season Winter", "Season Spring Ground",
                        "Season Summer Ground", "Season Fall Ground", "Season Winter Ground")
                .schema(PropertySchema.builder()
                        .text(SEASON_PROPERTY).required()
                        .build())
                .build());
        roles.put(POI, LayerRole.builder(POI)
                .onMaps(Glazz2dRoles::isEngineMap)
                .displayName(text("Points of interest", "Interessante Orte", "注目地点"))
                .layerKinds(LayerKind.OBJECTS)
                .names("POI")
                .build());
        roles.put(NPC_SPOTS, LayerRole.builder(NPC_SPOTS)
                .onMaps(Glazz2dRoles::isEngineMap)
                .displayName(text("NPC places", "NPC-Plätze", "NPC の位置"))
                .layerKinds(LayerKind.OBJECTS)
                .names("NPC Spots")
                .build());
        roles.put(LIGHTS, LayerRole.builder(LIGHTS)
                .onMaps(Glazz2dRoles::isEngineMap)
                .displayName(text("Lights", "Lichter", "ライト"))
                .layerKinds(LayerKind.OBJECTS)
                .maxPerMap(1)
                .names("Lights")
                .build());
        roles.put(FORAGE, LayerRole.builder(FORAGE)
                .onMaps(Glazz2dRoles::isEngineMap)
                .displayName(text("Forage", "Sammelgut", "採集物"))
                .layerKinds(LayerKind.OBJECTS)
                .names("Forage")
                .build());
        roles.put(CUTSCENE_TRIGGERS, LayerRole.builder(CUTSCENE_TRIGGERS)
                .onMaps(Glazz2dRoles::isEngineMap)
                .displayName(text("Cutscene triggers", "Zwischensequenz-Auslöser", "カットシーンのトリガー"))
                .layerKinds(LayerKind.OBJECTS)
                .names("Cutscene Triggers")
                .build());
        return java.util.Collections.unmodifiableMap(roles);
    }

    /**
     * Makes a text in English, German and Japanese.
     *
     * @param english  the English text
     * @param german   the German text
     * @param japanese the Japanese text
     * @return the text
     */
    @NotNull
    static LocalizedText text(@NotNull final String english,
                              @NotNull final String german,
                              @NotNull final String japanese) {
        return LocalizedText.of(english, Map.of("de", german, "ja", japanese));
    }
}
