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

import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.glazz2d.Glazz2dRoles;
import de.splatgames.parison.glazz2d.world.XmlTree;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.extension.MapCheck;
import de.splatgames.parison.map.api.extension.MapCheckContext;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tile;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.LocalizedText;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Checks a map against the engine's map contract ({@link MapContract}) and reports each problem with its place: the
 * map, the layer, or the object.
 *
 * <h2>When it applies</h2>
 * Only to maps that follow the contract: those with the map property {@code env.tod.stops}, the first property the
 * contract defines. Other maps of a project, such as interiors with properties of their own, are left alone.
 *
 * <h2>Errors</h2>
 * A contract map property missing, of another Tiled type or not readable as its type (numbers, colors, vectors of
 * three numbers, the time-of-day stops and names, every weather kind's properties); a layer property of the contract
 * missing; an ambient rule or a critter species' rules missing, mistyped or naming tiles without animation; an ambient
 * point without its properties or naming a tree or object that does not exist; a critter home, spot or zone that
 * breaks its rules; forage of an unknown type, of the wrong shape, with a polygon off the tile grid or unreadable
 * items; an animal sprite near the critter homes that is no home's sprite; an activity of the wrong shape, mode or
 * items, named twice or naming what does not exist; a light of unknown type or shape, without a required property or
 * with an unreadable gradient or flicker wave; a burning lantern sprite without exactly one lamp; a lamp, spot or
 * steam naming an object or tile that does not exist; a window or chimney naming no building.
 *
 * <h2>Warnings</h2>
 * Map properties the contract does not know: the game may read more.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ContractChecks implements MapCheck {

    /**
     * Writes the failures of rule groups, with their stack traces.
     */
    @NotNull
    private static final System.Logger LOG = System.getLogger(ContractChecks.class.getName());

    /**
     * The map property whose presence means a map follows the contract.
     */
    @NotNull
    public static final String MARKER = "env.tod.stops";

    /**
     * A light's target: an object by its Tiled id, or a tile by layer name and cell.
     */
    @NotNull
    private static final Pattern TARGET = Pattern.compile("object:(\\d+)|tile:(.+):(\\d+),(\\d+)");

    /**
     * A forage area's item with its weight and seasons.
     */
    @NotNull
    private static final Pattern AREA_ITEM = Pattern.compile(
            "[a-z0-9_]+:item/[a-z0-9_]+(=\\d+)?(@([a-z]+(\\+[a-z]+)*))?");

    /**
     * An item id.
     */
    @NotNull
    private static final Pattern ITEM = Pattern.compile("[a-z0-9_]+:item/[a-z0-9_]+");

    /**
     * An item with a count.
     */
    @NotNull
    private static final Pattern COUNTED_ITEM = Pattern.compile("[a-z0-9_]+:item/[a-z0-9_]+=\\d+");

    /**
     * A Python float as text, without the special values.
     */
    @NotNull
    private static final Pattern FLOAT = Pattern.compile(
            "[+-]?((\\d+(_\\d+)*)(\\.(\\d+(_\\d+)*)?)?|\\.\\d+(_\\d+)*)([eE][+-]?\\d+(_\\d+)*)?");

    /**
     * The special values of a Python float, in lower case.
     */
    @NotNull
    private static final Set<String> SPECIAL = Set.of("inf", "+inf", "-inf", "infinity", "+infinity", "-infinity",
            "nan", "+nan", "-nan");

    /**
     * A Python int as text.
     */
    @NotNull
    private static final Pattern INT = Pattern.compile("[+-]?\\d+(_\\d+)*");

    /**
     * The weather properties every kind has.
     */
    @NotNull
    private static final List<String> WEATHER_COMMON = List.of("overcast", "particles", "fall", "drift",
            "drift_scaled", "sway", "sway_freq", "sway_freq_scaled", "speed_min", "speed_var", "shape", "colors",
            "alpha");

    /**
     * The weather properties of each particle shape.
     */
    @NotNull
    private static final Map<String, List<String>> WEATHER_SHAPE = Map.of("streak", List.of("length", "slant"),
            "flake", List.of("big_share"), "leaf", List.of("flip"));

    /**
     * The contract checked against.
     */
    @NotNull
    private final MapContract contract;

    /**
     * Creates the checks of the contract the module ships, the data file {@code contract.json} beside
     * {@link MapContract}, which is read once for all instances.
     */
    public ContractChecks() {
        this(MapContract.SHIPPED);
    }

    /**
     * Creates the checks of a contract.
     *
     * @param contract the contract
     * @throws NullPointerException if {@code contract} is {@code null}
     */
    ContractChecks(@NotNull final MapContract contract) {
        this.contract = Objects.requireNonNull(contract, "contract");
    }

    /**
     * Checks a map, if it follows the contract.
     *
     * @param context the map and its tilesets
     * @return the problems, in the order the checks find them; none for a map that does not follow the contract
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @NotNull
    @Override
    public List<MapProblem> check(@NotNull final MapCheckContext context) {
        Objects.requireNonNull(context, "context");
        final MapHead head = context.map().head();
        if (!"orthogonal".equals(head.orientation())) {
            return collisionOffEngineMaps(head);
        }
        if (head.infinite()) {
            // The engine's world of an infinite map carries its collision; the contract is checked on finite maps.
            return List.of();
        }
        final Map<String, Property> properties = properties(head.properties());
        if (!properties.containsKey(MARKER)) {
            return List.of();
        }
        final Run run = new Run(context, this.contract, properties);
        run.guarded("map properties", run::mapProperties);
        run.guarded("layer properties", run::layerProperties);
        run.guarded("ambient life", run::ambient);
        run.guarded("forage", run::forage);
        run.guarded("critter sprites", run::critterSprites);
        run.guarded("activities", run::activities);
        run.guarded("lights", run::lights);
        return List.copyOf(run.problems);
    }

    /**
     * Warns about layers classed as the engine's collision on a map the engine cannot read: a map that is not
     * orthogonal has no pixels for the engine, so such a layer blocks nothing there, while a layer named
     * {@code collision} without the class keeps the Map module's built-in collision.
     *
     * @param head the map's head
     * @return a warning per such layer
     */
    @NotNull
    private static List<MapProblem> collisionOffEngineMaps(@NotNull final MapHead head) {
        final List<MapProblem> problems = new ArrayList<>();
        for (final Layer layer : head.allLayers()) {
            final String className = layer.className();
            if (className.equals(Glazz2dRoles.id(Glazz2dRoles.COLLISION))
                    || className.equals(Glazz2dRoles.id(Glazz2dRoles.SEASON_COLLISION))) {
                problems.add(MapProblem.of(MapProblem.Severity.WARNING, "collision-off-engine-map", text(
                        "This layer is the Glazz2D engine's collision, but the engine reads only orthogonal maps, so "
                                + "it blocks nothing here. Remove its class to use the map's own collision.",
                        "Diese Ebene ist die Kollision der Glazz2D-Engine, aber die Engine liest nur orthogonale "
                                + "Karten, hier blockiert sie also nichts. Entferne ihre Klasse, um die Kollision der "
                                + "Karte zu nutzen.",
                        "このレイヤーは Glazz2D エンジンの当たり判定ですが、エンジンは直交マップしか読まないため、"
                                + "ここでは何も遮りません。マップ自体の当たり判定を使うにはクラスを外してください。"))
                        .onLayer(layer.id()).from(Glazz2dModule.ID.value()));
            }
        }
        return List.copyOf(problems);
    }

    /**
     * Names the checks.
     *
     * @return {@code ContractChecks[221 map properties]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ContractChecks[" + this.contract.map().size() + " map properties]";
    }

    /**
     * Checks a value against a contract type.
     *
     * @param type the contract type
     * @param raw  the value as text
     * @return {@code null} if the value is valid, else what it is not, such as {@code float}
     */
    @Nullable
    static String badValue(@NotNull final String type, @NotNull final String raw) {
        return switch (type) {
            case "float" -> isFloat(raw) ? null : "float";
            case "int", "object" -> isInt(raw) ? null : type;
            case "bool" -> raw.equals("true") || raw.equals("false") ? null : "bool";
            case "color" -> raw.startsWith("#") && (raw.length() == 7 || raw.length() == 9)
                    && raw.substring(1).matches("[0-9a-fA-F]+") ? null : "color";
            case "vec3" -> {
                final String[] parts = raw.split(",", -1);
                boolean numbers = parts.length == 3;
                for (final String part : parts) {
                    numbers &= isFloat(part);
                }
                yield numbers ? null : "vec3";
            }
            default -> null;
        };
    }

    /**
     * Tells whether a text is a number as Python's {@code float} reads it.
     *
     * @param raw the text
     * @return {@code true} if it reads
     */
    static boolean isFloat(@NotNull final String raw) {
        final String text = strip(raw);
        return FLOAT.matcher(text).matches() || SPECIAL.contains(text.toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * Tells whether a text is an integer as Python's {@code int} reads it.
     *
     * @param raw the text
     * @return {@code true} if it reads
     */
    static boolean isInt(@NotNull final String raw) {
        return INT.matcher(strip(raw)).matches();
    }

    /**
     * Reads a number as Python's {@code float} does.
     *
     * @param raw the text
     * @return the number
     * @throws NumberFormatException if it does not read
     */
    static double toFloat(@NotNull final String raw) {
        final String text = strip(raw).replace("_", "");
        final String lower = text.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith("inf") || lower.endsWith("infinity")) {
            return lower.startsWith("-") ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
        }
        if (lower.endsWith("nan")) {
            return Double.NaN;
        }
        if (!FLOAT.matcher(text).matches()) {
            throw new NumberFormatException(raw);
        }
        return Double.parseDouble(text);
    }

    /**
     * Reads an integer as Python's {@code int} does.
     *
     * @param raw the text
     * @return the integer, saturated to the range of a long
     * @throws NumberFormatException if it does not read
     */
    static long toInt(@NotNull final String raw) {
        if (!isInt(raw)) {
            throw new NumberFormatException(raw);
        }
        final java.math.BigInteger value = new java.math.BigInteger(strip(raw).replace("_", ""));
        return value.bitLength() < 64 ? value.longValue() : value.signum() < 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
    }

    /**
     * Parses a gradient: stops {@code "pos alpha [#rrggbb]"} separated by {@code ;}, positions rising from 0 to 1.
     *
     * @param text the gradient
     * @return {@code null} if it parses, else the problem
     */
    @Nullable
    static String gradientProblem(@NotNull final String text) {
        double last = Double.NEGATIVE_INFINITY;
        for (final String part : text.split(";", -1)) {
            final String[] fields = words(part);
            if (fields.length != 2 && fields.length != 3) {
                return "stop \"" + part + "\"";
            }
            if (!isFloat(fields[0]) || !isFloat(fields[1])) {
                return "stop \"" + part + "\"";
            }
            final double position = toFloat(fields[0]);
            if (!(position >= 0 && position <= 1)) {
                return "position " + fields[0];
            }
            if (fields.length == 3 && !(fields[2].startsWith("#") && (fields[2].length() == 7
                    || fields[2].length() == 9))) {
                return "color " + fields[2];
            }
            if (position < last) {
                return "positions not rising";
            }
            last = position;
        }
        return null;
    }

    /**
     * Parses a flicker wave: parts {@code "amp freq phase"} separated by {@code ;}.
     *
     * @param text the wave
     * @return {@code null} if it parses, else the problem
     */
    @Nullable
    static String waveProblem(@NotNull final String text) {
        for (final String part : text.split(";", -1)) {
            final String[] fields = words(part);
            if (fields.length != 3 || !isFloat(fields[0]) || !isFloat(fields[1]) || !isFloat(fields[2])) {
                return "part \"" + part + "\"";
            }
        }
        return null;
    }

    /**
     * Splits a text at runs of white space, as Python's {@code str.split()} does.
     *
     * @param text the text
     * @return the words
     */
    @NotNull
    static String[] words(@NotNull final String text) {
        final String stripped = strip(text);
        return stripped.isEmpty() ? new String[0] : stripped.split("\\s+");
    }

    /**
     * Strips white space from both ends, as Python does.
     *
     * @param text the text
     * @return the stripped text
     */
    @NotNull
    static String strip(@NotNull final String text) {
        int start = 0;
        int end = text.length();
        while (start < end && !XmlTree.hasContent(text.substring(start, start + 1))) {
            start++;
        }
        while (end > start && !XmlTree.hasContent(text.substring(end - 1, end))) {
            end--;
        }
        return text.substring(start, end);
    }

    /**
     * Returns properties by name, a later one of a name winning.
     *
     * @param list the properties
     * @return the properties by name
     */
    @NotNull
    static Map<String, Property> properties(@NotNull final List<Property> list) {
        final Map<String, Property> byName = new LinkedHashMap<>();
        for (final Property property : list) {
            byName.put(property.name(), property);
        }
        return byName;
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

    /**
     * One run of the checks over one map, with the indexes the rules share.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Run {

        /**
         * The problems found so far.
         */
        @NotNull
        final List<MapProblem> problems = new ArrayList<>();

        /**
         * The map and its tilesets.
         */
        @NotNull
        private final MapCheckContext context;

        /**
         * The map.
         */
        @NotNull
        private final TileMap map;

        /**
         * The contract.
         */
        @NotNull
        private final MapContract contract;

        /**
         * The map's properties by name.
         */
        @NotNull
        private final Map<String, Property> ref;

        /**
         * Every object by its Tiled id, the last of an id winning.
         */
        @NotNull
        private final Map<Long, Placed> objects = new HashMap<>();

        /**
         * The Tiled ids of the tile objects.
         */
        @NotNull
        private final Set<Long> sprites = new HashSet<>();

        /**
         * The first layer of each name.
         */
        @NotNull
        private final Map<String, Layer> layers = new LinkedHashMap<>();

        /**
         * Starts a run and indexes the map.
         *
         * @param context  the map and its tilesets
         * @param contract the contract
         * @param ref      the map's properties by name
         */
        Run(@NotNull final MapCheckContext context,
            @NotNull final MapContract contract,
            @NotNull final Map<String, Property> ref) {
            this.context = context;
            this.map = context.map();
            this.contract = contract;
            this.ref = ref;
            for (final Layer layer : this.map.head().allLayers()) {
                this.layers.putIfAbsent(layer.name(), layer);
                if (layer.kind() == LayerKind.OBJECTS) {
                    this.map.objectsOf(layer.id()).ifPresent(set -> set.objects().forEach((id, object) -> {
                        final Placed placed = new Placed(layer, id, object);
                        this.objects.put((long) object.tmxId(), placed);
                        if (object.gid() != 0) {
                            this.sprites.add((long) object.tmxId());
                        }
                    }));
                }
            }
        }

        /**
         * Runs one group of rules, and reports a failure of it as a problem of its own, so the problems the other
         * groups find, and those this group found before it failed, are kept. The failure itself, with its stack
         * trace, goes to the server's log; the problem names only the group.
         *
         * @param group the group's name, in English
         * @param rules the rules
         */
        void guarded(@NotNull final String group, @NotNull final Runnable rules) {
            try {
                rules.run();
            } catch (final RuntimeException exception) {
                LOG.log(System.Logger.Level.WARNING, "The Glazz2D contract rules of " + group + " failed on the map "
                        + this.context.mapId(), exception);
                this.add(MapProblem.Severity.ERROR, "check-failed", text(
                        "The rules of " + group + " could not all be checked.",
                        "Die Regeln für " + group + " ließen sich nicht alle prüfen.",
                        group + " のルールをすべて確認できませんでした。"), null);
            }
        }

        /**
         * Checks the map's properties: required, optional, unknown, the time of day and the weather kinds.
         */
        void mapProperties() {
            for (final MapContract.Prop prop : this.contract.mapOptional()) {
                final Property found = this.ref.get(prop.name());
                if (found != null) {
                    this.value(found, prop, null, "map-property");
                }
            }
            for (final MapContract.Prop prop : this.contract.map()) {
                final Property found = this.ref.get(prop.name());
                if (found == null) {
                    this.add(MapProblem.Severity.ERROR, "map-property-missing", text(
                            "The map property " + prop.name() + " is missing.",
                            "Die Karteneigenschaft " + prop.name() + " fehlt.",
                            "マップのプロパティ " + prop.name() + " がありません。"), null);
                } else {
                    this.value(found, prop, null, "map-property");
                }
            }
            final Set<String> known = this.contract.knownMapProperties();
            for (final String name : new java.util.TreeSet<>(this.ref.keySet())) {
                if (!known.contains(name)) {
                    this.add(MapProblem.Severity.WARNING, "map-property-unknown", text(
                            "The map property " + name + " is not in the contract; the game may still read it.",
                            "Die Karteneigenschaft " + name + " steht nicht im Vertrag; das Spiel liest sie "
                                    + "vielleicht trotzdem.",
                            "マップのプロパティ " + name + " は仕様にありません（ゲームが読む可能性はあります）。"), null);
                }
            }
            final Property stops = this.ref.get(MARKER);
            if (stops != null) {
                try {
                    final String[] parts = stops.value().split(",", -1);
                    double last = Double.NEGATIVE_INFINITY;
                    boolean ordered = true;
                    for (final String part : parts) {
                        final double value = toFloat(part);
                        ordered &= value >= last && value >= 0 && value <= 1;
                        last = value;
                    }
                    if (!ordered) {
                        this.add(MapProblem.Severity.ERROR, "tod-stops", text(
                                "The stops of env.tod.stops do not rise within 0 to 1.",
                                "Die Stufen von env.tod.stops steigen nicht innerhalb von 0 bis 1.",
                                "env.tod.stops の段階が 0〜1 の範囲で昇順になっていません。"), null);
                    }
                    final Property names = this.ref.get("env.tod.names");
                    if (names != null && names.value().split(",", -1).length != parts.length) {
                        this.add(MapProblem.Severity.ERROR, "tod-names", text(
                                "env.tod.names does not name every stop of env.tod.stops.",
                                "env.tod.names benennt nicht jede Stufe von env.tod.stops.",
                                "env.tod.names の数が env.tod.stops の段階数と一致しません。"), null);
                    }
                } catch (final NumberFormatException exception) {
                    this.add(MapProblem.Severity.ERROR, "tod-stops", text(
                            "env.tod.stops cannot be read.", "env.tod.stops ist nicht lesbar.",
                            "env.tod.stops を読み取れません。"), null);
                }
            }
            final Property kinds = this.ref.get("weather.kinds");
            if (kinds != null) {
                for (final String raw : kinds.value().split(",", -1)) {
                    final String kind = strip(raw);
                    final Property shapeProperty = this.ref.get("weather." + kind + ".shape");
                    final String shape = shapeProperty == null ? null : shapeProperty.value();
                    final List<String> needed = new ArrayList<>(WEATHER_COMMON);
                    needed.addAll(WEATHER_SHAPE.getOrDefault(shape == null ? "" : shape, List.of()));
                    for (final String property : needed) {
                        if (!this.ref.containsKey("weather." + kind + "." + property)) {
                            this.add(MapProblem.Severity.ERROR, "weather-property-missing", text(
                                    "The weather " + kind + " lacks weather." + kind + "." + property + ".",
                                    "Dem Wetter " + kind + " fehlt weather." + kind + "." + property + ".",
                                    "天気 " + kind + " に weather." + kind + "." + property + " がありません。"), null);
                        }
                    }
                    if (shape == null || !WEATHER_SHAPE.containsKey(shape)) {
                        this.add(MapProblem.Severity.ERROR, "weather-shape", text(
                                "The weather " + kind + " has the unknown shape " + shape + ".",
                                "Das Wetter " + kind + " hat die unbekannte Form " + shape + ".",
                                "天気 " + kind + " の形 " + shape + " は不明です。"), null);
                    }
                }
            }
        }

        /**
         * Checks the properties the contract asks of named layers.
         */
        void layerProperties() {
            for (final MapContract.GroupProp group : this.contract.groups()) {
                final Layer layer = this.layers.get(group.layer());
                if (layer == null) {
                    this.add(MapProblem.Severity.ERROR, "layer-missing", text(
                            "The layer " + group.layer() + " is missing.",
                            "Die Ebene " + group.layer() + " fehlt.",
                            "レイヤー " + group.layer() + " がありません。"), null);
                    continue;
                }
                final Property found = properties(layer.properties()).get(group.prop().name());
                if (found == null) {
                    this.add(MapProblem.Severity.ERROR, "layer-property-missing", text(
                            "The layer lacks the property " + group.prop().name() + ".",
                            "Der Ebene fehlt die Eigenschaft " + group.prop().name() + ".",
                            "このレイヤーにプロパティ " + group.prop().name() + " がありません。"),
                            new Place(layer, null, null));
                } else {
                    this.value(found, group.prop(), new Place(layer, null, null), "layer-property");
                }
            }
        }

        /**
         * Checks the ambient layer's rules, its species and its points, homes, spots and zones.
         */
        void ambient() {
            final Layer layer = this.layers.get("Ambient");
            if (layer == null) {
                this.add(MapProblem.Severity.ERROR, "ambient-missing", text("The object layer Ambient is missing.",
                        "Die Objektebene Ambient fehlt.", "オブジェクトレイヤー Ambient がありません。"), null);
                return;
            }
            final Place onLayer = new Place(layer, null, null);
            final Map<String, Property> rules = properties(layer.properties());
            for (final MapContract.Prop prop : this.contract.ambient()) {
                final Property found = rules.get(prop.name());
                if (found == null) {
                    this.add(MapProblem.Severity.ERROR, "ambient-rule-missing", text(
                            "The ambient rule " + prop.name() + " is missing.",
                            "Die Ambient-Regel " + prop.name() + " fehlt.",
                            "環境ルール " + prop.name() + " がありません。"), onLayer);
                } else {
                    this.value(found, prop, onLayer, "ambient-rule");
                }
            }
            this.animations(rules, onLayer, "butterfly", "variants", List.of("fly_tile", "rest_tile"));
            this.animations(rules, onLayer, "bird", "species", List.of("sit_tile", "fly_tile"));
            final Map<String, String> behaviors = this.critters(rules, onLayer);
            this.gulls(rules, onLayer);
            this.map.objectsOf(layer.id()).ifPresent(set -> set.objects().forEach((id, object) ->
                    this.ambientObject(new Place(layer, id, object), object, behaviors, rules)));
        }

        /**
         * Checks that a tileset the ambient rules name has animations at the tiles its rules name, in every row.
         *
         * @param rules   the ambient rules
         * @param onLayer the ambient layer
         * @param kind    the animal, {@code butterfly} or {@code bird}
         * @param rowsKey the rule that counts the rows
         * @param needed  the rules that name a tile in each row
         */
        private void animations(@NotNull final Map<String, Property> rules,
                                @NotNull final Place onLayer,
                                @NotNull final String kind,
                                @NotNull final String rowsKey,
                                @NotNull final List<String> needed) {
            try {
                final String path = required(rules, "ambient." + kind + ".tileset");
                final long rows = toInt(required(rules, "ambient." + kind + "." + rowsKey));
                final long stride = toInt(required(rules, "ambient." + kind + ".stride"));
                final Tileset tileset = this.tileset(path);
                final Set<Integer> animated = animated(tileset);
                for (final String rule : needed) {
                    final long local = toInt(required(rules, "ambient." + kind + "." + rule));
                    final long missing = missingRows(animated, rows, stride, local);
                    if (missing > 0) {
                        this.add(MapProblem.Severity.ERROR, "tileset-animation-missing", text(
                                "The tileset " + path + " has no animation " + rule + " in " + missing + " rows.",
                                "Dem Tileset " + path + " fehlt die Animation " + rule + " in " + missing
                                        + " Zeilen.",
                                "タイルセット " + path + " の " + missing + " 行にアニメーション " + rule
                                        + " がありません。"), onLayer);
                    }
                }
            } catch (final IllegalArgumentException exception) {
                this.unreadableTileset(kind, exception, onLayer);
            }
        }

        /**
         * Checks the moving critters: each species' behavior, its rules and the animations its tiles name.
         *
         * @param rules   the ambient rules
         * @param onLayer the ambient layer
         * @return the behavior of each species
         */
        @NotNull
        private Map<String, String> critters(@NotNull final Map<String, Property> rules,
                                             @NotNull final Place onLayer) {
            final Map<String, String> behaviors = new LinkedHashMap<>();
            final Property list = rules.get("ambient.critters");
            final List<String> species = new ArrayList<>();
            if (list != null) {
                for (final String raw : list.value().split(",", -1)) {
                    if (!strip(raw).isEmpty()) {
                        species.add(strip(raw));
                    }
                }
            }
            for (final String name : species) {
                final String prefix = "ambient.critter." + name + ".";
                final Property behavior = rules.get(prefix + "behavior");
                behaviors.put(name, behavior == null ? null : behavior.value());
                final String value = behavior == null ? null : behavior.value();
                if (value == null || !this.contract.critterKeys().containsKey(value) || value.equals("_resident")) {
                    this.add(MapProblem.Severity.ERROR, "critter-behavior", text(
                            "The species " + name + " has the unknown behavior " + value + ".",
                            "Die Art " + name + " hat das unbekannte Verhalten " + value + ".",
                            "種 " + name + " の行動 " + value + " は不明です。"), onLayer);
                    continue;
                }
                final List<String> needed = new ArrayList<>(List.of("tileset", "anchor", "behavior",
                        "active_from_tod", "active_to_tod"));
                if (this.contract.resident().contains(value)) {
                    needed.addAll(this.contract.critterKeys().get("_resident"));
                }
                needed.addAll(this.contract.critterKeys().get(value));
                final List<String> missing = new ArrayList<>();
                for (final String key : needed) {
                    if (!rules.containsKey(prefix + key)) {
                        missing.add(key);
                    }
                }
                if (!missing.isEmpty()) {
                    final String shown = String.join(", ", missing.subList(0, Math.min(6, missing.size())));
                    this.add(MapProblem.Severity.ERROR, "critter-rule-missing", text(
                            "The species " + name + " lacks the rules " + shown + ".",
                            "Der Art " + name + " fehlen die Regeln " + shown + ".",
                            "種 " + name + " にルール " + shown + " がありません。"), onLayer);
                    continue;
                }
                for (final String key : needed) {
                    final String type = this.contract.critterTypes().getOrDefault(key, "string");
                    this.value(rules.get(prefix + key), new MapContract.Prop(prefix + key, type, null), onLayer,
                            "ambient-rule");
                }
                final Property faces = rules.get(prefix + "faces");
                if (faces != null && !faces.value().equals("left") && !faces.value().equals("right")) {
                    this.add(MapProblem.Severity.ERROR, "critter-faces", text(
                            "The species " + name + " faces neither left nor right.",
                            "Die Art " + name + " blickt weder nach links noch nach rechts.",
                            "種 " + name + " の向きが left でも right でもありません。"), onLayer);
                }
                try {
                    final String path = rules.get(prefix + "tileset").value();
                    final Set<Integer> animated = animated(this.tileset(path));
                    for (final String key : needed) {
                        if (key.endsWith("_tile") && !animated.contains((int) toInt(rules.get(prefix + key)
                                .value()))) {
                            this.add(MapProblem.Severity.ERROR, "tileset-animation-missing", text(
                                    "The tileset " + path + " has no animation at " + prefix + key + ".",
                                    "Dem Tileset " + path + " fehlt die Animation von " + prefix + key + ".",
                                    "タイルセット " + path + " に " + prefix + key + " のアニメーションがありません。"),
                                    onLayer);
                        }
                    }
                } catch (final IllegalArgumentException exception) {
                    this.unreadableTileset(name, exception, onLayer);
                }
            }
            return behaviors;
        }

        /**
         * Checks that the gulls' tileset has an animation at every tile the gull rules name.
         *
         * @param rules   the ambient rules
         * @param onLayer the ambient layer
         */
        private void gulls(@NotNull final Map<String, Property> rules, @NotNull final Place onLayer) {
            boolean any = false;
            for (final MapContract.Prop prop : this.contract.ambient()) {
                any |= prop.name().startsWith("ambient.gull.");
            }
            if (!any) {
                return;
            }
            try {
                final String path = required(rules, "ambient.gull.tileset");
                final Set<Integer> animated = animated(this.tileset(path));
                for (final MapContract.Prop prop : this.contract.ambient()) {
                    if (prop.name().startsWith("ambient.gull.") && prop.name().endsWith("_tile")
                            && !animated.contains((int) toInt(required(rules, prop.name())))) {
                        this.add(MapProblem.Severity.ERROR, "tileset-animation-missing", text(
                                "The tileset " + path + " has no animation at " + prop.name() + ".",
                                "Dem Tileset " + path + " fehlt die Animation von " + prop.name() + ".",
                                "タイルセット " + path + " に " + prop.name() + " のアニメーションがありません。"),
                                onLayer);
                    }
                }
            } catch (final IllegalArgumentException exception) {
                this.unreadableTileset("gull", exception, onLayer);
            }
        }

        /**
         * Checks one object of the ambient layer.
         *
         * @param place     the object's place
         * @param object    the object
         * @param behaviors the behavior of each species
         * @param rules     the ambient rules
         */
        private void ambientObject(@NotNull final Place place,
                                   @NotNull final MapObject object,
                                   @NotNull final Map<String, String> behaviors,
                                   @NotNull final Map<String, Property> rules) {
            final String type = object.type();
            final Map<String, Property> p = properties(object.properties());
            if (type.equals("critter_home")) {
                final String species = value(p, "species");
                if (!behaviors.containsKey(species) || !in(this.contract.resident(), behaviors.get(species))) {
                    this.add(MapProblem.Severity.ERROR, "critter-home-species", text(
                            "The species " + species + " of this critter home is no resident species of the rules.",
                            "Die Art " + species + " dieser Tierheimat ist keine ortsfeste Art der Regeln.",
                            "この生き物の住処の種 " + species + " はルールの定住種ではありません。"), place);
                }
                if (p.containsKey("sprite") && !this.isSprite(p.get("sprite"))) {
                    this.missingObject("critter-home-sprite", "sprite", p.get("sprite").value(), place);
                }
                if (p.containsKey("zone")) {
                    final Placed zone = this.object(p.get("zone"));
                    if (zone == null || !zone.object().type().equals(this.contract.critterZone().type())) {
                        this.add(MapProblem.Severity.ERROR, "critter-home-zone", text(
                                "The zone " + p.get("zone").value() + " of this critter home is no critter_zone.",
                                "Die Zone " + p.get("zone").value() + " dieser Tierheimat ist keine critter_zone.",
                                "この住処のゾーン " + p.get("zone").value() + " は critter_zone ではありません。"),
                                place);
                    }
                }
                if (object.shape() != ObjectShape.POINT) {
                    this.wrongShape("point", place);
                }
            }
            if (type.equals("critter_spot")) {
                final String species = value(p, "species");
                if (!behaviors.containsKey(species) || in(this.contract.resident(), behaviors.get(species))) {
                    this.add(MapProblem.Severity.ERROR, "critter-spot-species", text(
                            "The species " + species + " of this critter spot is no visiting species of the rules.",
                            "Die Art " + species + " dieses Tierplatzes ist keine Besucher-Art der Regeln.",
                            "この生き物の場所の種 " + species + " はルールの訪問種ではありません。"), place);
                }
                if (p.containsKey("object") && !this.isSprite(p.get("object"))) {
                    this.missingObject("critter-spot-object", "object", p.get("object").value(), place);
                }
                if (!p.containsKey("weight")) {
                    this.missing("weight", place, "property");
                }
                if (object.shape() != ObjectShape.POINT) {
                    this.wrongShape("point", place);
                }
            }
            if (type.equals(this.contract.critterZone().type())) {
                if (object.shape() != ObjectShape.POLYGON) {
                    this.wrongShape("polygon", place);
                    return;
                }
                if (!this.onGrid(object, true)) {
                    this.add(MapProblem.Severity.ERROR, "zone-off-grid", text(
                            "The polygon does not lie on the tile grid with straight edges.",
                            "Das Polygon liegt nicht mit geraden Kanten auf dem Kachelraster.",
                            "多角形がタイルのグリッド上に直線の辺で置かれていません。"), place);
                }
                if (!in(this.contract.critterGrounds(), value(p, "ground"))) {
                    this.add(MapProblem.Severity.ERROR, "zone-ground", text(
                            "The zone's ground " + value(p, "ground") + " is not land, water or bank.",
                            "Der Boden " + value(p, "ground") + " der Zone ist nicht land, water oder bank.",
                            "ゾーンの地面 " + value(p, "ground") + " は land、water、bank のいずれでもありません。"),
                            place);
                }
            }
            for (final MapContract.Prop prop : this.contract.ambientPoints().getOrDefault(type, List.of())) {
                if (!p.containsKey(prop.name())) {
                    this.missing(prop.name(), place, "property");
                } else {
                    this.value(p.get(prop.name()), prop, place, "property");
                }
            }
            if (type.equals("bird_perch") && p.containsKey("tree") && !this.isSprite(p.get("tree"))) {
                this.missingObject("perch-tree", "tree", p.get("tree").value(), place);
            }
            if (type.equals("gull_spot") && p.containsKey("object") && !this.isSprite(p.get("object"))) {
                this.missingObject("gull-object", "object", p.get("object").value(), place);
            }
            for (final MapContract.Prop prop : this.contract.ambientOptional().getOrDefault(type, List.of())) {
                if (p.containsKey(prop.name())) {
                    this.value(p.get(prop.name()), prop, place, "property");
                }
            }
            if (type.equals("bird_perch") && p.containsKey("species")) {
                try {
                    final Tileset birds = this.tileset(required(rules, "ambient.bird.tileset"));
                    final long stride = toInt(required(rules, "ambient.bird.stride"));
                    final long species = toInt(p.get("species").value());
                    if (stride <= 0 || species < 0 || species >= birds.tileCount() / stride) {
                        this.add(MapProblem.Severity.ERROR, "perch-species", text(
                                "The bird species " + species + " is not in the bird tileset.",
                                "Die Vogelart " + species + " fehlt im Vogel-Tileset.",
                                "鳥の種 " + species + " は鳥のタイルセットにありません。"), place);
                    }
                } catch (final IllegalArgumentException exception) {
                    this.unreadableTileset("bird", exception, place);
                }
            }
        }

        /**
         * Checks the forage of every object layer whose property {@code forage} is {@code true}.
         */
        void forage() {
            for (final Layer layer : this.map.head().allLayers()) {
                final Property flag = properties(layer.properties()).get("forage");
                if (layer.kind() != LayerKind.OBJECTS || flag == null || !flag.value().equals("true")) {
                    continue;
                }
                this.map.objectsOf(layer.id()).ifPresent(set -> set.objects().forEach((id, object) ->
                        this.forageObject(new Place(layer, id, object), object)));
            }
        }

        /**
         * Checks one forage object.
         *
         * @param place  its place
         * @param object the object
         */
        private void forageObject(@NotNull final Place place, @NotNull final MapObject object) {
            final MapContract.Kind kind = this.contract.forage().get(object.type());
            if (kind == null) {
                this.add(MapProblem.Severity.ERROR, "forage-type", text(
                        "Forage of the unknown type " + object.type() + ".",
                        "Sammelgut vom unbekannten Typ " + object.type() + ".",
                        "不明な種類の採集物です: " + object.type() + "。"), place);
                return;
            }
            final Map<String, Property> p = properties(object.properties());
            final String shape = switch (object.shape()) {
                case ELLIPSE -> "Ellipse";
                case POINT -> "Punkt";
                case POLYGON -> "Polygon";
                default -> "Rechteck";
            };
            if (!shape.equals(kind.shape())) {
                this.wrongShape(english(kind.shape()), place);
            }
            if (shape.equals("Polygon")) {
                if (!this.onGrid(object, false)) {
                    this.add(MapProblem.Severity.ERROR, "forage-off-grid", text(
                            "The polygon does not lie on the tile grid: every corner on a tile corner, at least 4.",
                            "Das Polygon liegt nicht auf dem Kachelraster: jede Ecke auf einer Kachelecke, "
                                    + "mindestens 4.",
                            "多角形がタイルのグリッド上にありません（各頂点をタイルの角に、4 つ以上）。"), place);
                } else if (!this.straight(object)) {
                    this.add(MapProblem.Severity.ERROR, "forage-diagonal", text(
                            "The polygon has slanted edges; only horizontal and vertical edges along the tiles.",
                            "Das Polygon hat schräge Kanten; nur waagrecht und senkrecht, entlang der Kacheln.",
                            "多角形に斜めの辺があります。辺はタイルに沿った水平・垂直のみです。"), place);
                }
            }
            final boolean spot = object.type().equals("forage_spot");
            if (spot && p.containsKey("tileset") != p.containsKey("tile")) {
                this.add(MapProblem.Severity.ERROR, "forage-tile-pair", text(
                        "tileset and tile come only together.", "tileset und tile nur zusammen.",
                        "tileset と tile は一緒に指定します。"), place);
            }
            if (spot && p.containsKey("harvested")) {
                this.value(p.get("harvested"), new MapContract.Prop("harvested", "int", null), place, "property");
                if (!p.containsKey("tile")) {
                    this.add(MapProblem.Severity.ERROR, "forage-harvested", text(
                            "harvested only with tileset and tile.", "harvested nur mit tileset und tile.",
                            "harvested は tileset と tile と一緒にのみ使えます。"), place);
                }
            }
            if (spot && p.containsKey("tile")) {
                if (p.containsKey("tileset")) {
                    this.value(p.get("tileset"), new MapContract.Prop("tileset", "string", null), place, "property");
                }
                this.value(p.get("tile"), new MapContract.Prop("tile", "int", null), place, "property");
            }
            for (final MapContract.Prop prop : kind.required()) {
                if (!p.containsKey(prop.name())) {
                    this.missing(prop.name(), place, "property");
                } else {
                    this.value(p.get(prop.name()), prop, place, "property");
                }
            }
            if (p.containsKey("seasons") && !this.seasons(p.get("seasons").value())) {
                this.badSeasons(p.get("seasons").value(), place);
            }
            if (object.type().equals("forage_area") && p.containsKey("items")) {
                final List<String> areaSeasons = new ArrayList<>();
                if (p.containsKey("seasons")) {
                    for (final String season : p.get("seasons").value().split(",", -1)) {
                        if (!season.isEmpty()) {
                            areaSeasons.add(season);
                        }
                    }
                }
                for (final String part : p.get("items").value().split(",", -1)) {
                    final Matcher matcher = AREA_ITEM.matcher(strip(part));
                    if (!matcher.matches()) {
                        this.add(MapProblem.Severity.ERROR, "forage-items", text(
                                "The item \"" + part + "\" is not <item id>=<weight>@<season>+<season>.",
                                "Der Eintrag \"" + part + "\" ist nicht <item id>=<gewicht>@<jahreszeit>+<jahreszeit>.",
                                "項目 \"" + part + "\" は <item id>=<重み>@<季節>+<季節> の形ではありません。"), place);
                        continue;
                    }
                    final String seasons = matcher.group(3) == null ? "" : matcher.group(3);
                    for (final String season : seasons.split("\\+", -1)) {
                        if (!season.isEmpty() && !this.contract.forageSeasons().contains(season)) {
                            this.add(MapProblem.Severity.ERROR, "forage-items", text(
                                    "The item \"" + part + "\" names the unknown season " + season + ".",
                                    "Der Eintrag \"" + part + "\" nennt die unbekannte Jahreszeit " + season + ".",
                                    "項目 \"" + part + "\" の季節 " + season + " は不明です。"), place);
                        } else if (!season.isEmpty() && !areaSeasons.isEmpty() && !areaSeasons.contains(season)) {
                            this.add(MapProblem.Severity.ERROR, "forage-items", text(
                                    "The item \"" + part + "\" names " + season + ", which is not in the area's "
                                            + "seasons.",
                                    "Der Eintrag \"" + part + "\" nennt " + season + ", das nicht in den "
                                            + "Jahreszeiten des Gebiets steht.",
                                    "項目 \"" + part + "\" の " + season + " はこの範囲の季節にありません。"), place);
                        }
                    }
                }
            }
            if (spot && p.containsKey("item") && !ITEM.matcher(p.get("item").value()).matches()) {
                this.add(MapProblem.Severity.ERROR, "forage-item", text(
                        "The item " + p.get("item").value() + " is no item id.",
                        "Das Item " + p.get("item").value() + " ist keine Item-ID.",
                        "アイテム " + p.get("item").value() + " はアイテム ID ではありません。"), place);
            }
        }

        /**
         * Checks that every sprite of a moving animal inside the region of the critter homes is a home's sprite, so the
         * home's seasons hide it while the animal is away.
         */
        void critterSprites() {
            final Layer ambient = this.layers.get("Ambient");
            if (ambient == null) {
                return;
            }
            final Set<Long> homeSprites = new HashSet<>();
            final List<double[]> homes = new ArrayList<>();
            this.map.objectsOf(ambient.id()).ifPresent(set -> set.objects().values().forEach(object -> {
                if (object.type().equals("critter_home")) {
                    final Property sprite = properties(object.properties()).get("sprite");
                    try {
                        homeSprites.add(toInt(sprite == null ? "0" : sprite.value()));
                    } catch (final NumberFormatException exception) {
                        homeSprites.add(0L);
                    }
                    homes.add(new double[] {object.x(), object.y()});
                }
            }));
            if (homes.isEmpty()) {
                return;
            }
            double left = Double.POSITIVE_INFINITY;
            double top = Double.POSITIVE_INFINITY;
            double right = Double.NEGATIVE_INFINITY;
            double bottom = Double.NEGATIVE_INFINITY;
            for (final double[] home : homes) {
                left = Math.min(left, home[0] - 32);
                top = Math.min(top, home[1] - 32);
                right = Math.max(right, home[0] + 32);
                bottom = Math.max(bottom, home[1] + 32);
            }
            final Map<Long, String> images = this.imageNames();
            final List<String> lone = new ArrayList<>();
            Place first = null;
            for (final long id : new java.util.TreeSet<>(this.sprites)) {
                final Placed sprite = this.objects.get(id);
                String name = images.getOrDefault(sprite.object().gid() & 0x0FFF_FFFFL, "");
                name = name.endsWith("_w") ? name.substring(0, name.length() - 2) : name;
                if (!this.contract.critterSprites().contains(name) || homeSprites.contains(id)) {
                    continue;
                }
                final double x = sprite.object().x() + sprite.object().width() / 2;
                final double y = sprite.object().y();
                if (left <= x && x <= right && top <= y && y <= bottom) {
                    lone.add(name + " " + id);
                    if (first == null) {
                        first = sprite.place();
                    }
                }
            }
            if (!lone.isEmpty()) {
                final String shown = String.join(", ", lone.subList(0, Math.min(5, lone.size())));
                this.add(MapProblem.Severity.ERROR, "critter-sprite-alone", text(
                        lone.size() + " animal sprites in the region of the moving animals have no critter_home: "
                                + shown + ".",
                        lone.size() + " Tier-Sprites in der Region der bewegten Tiere haben keine critter_home: "
                                + shown + ".",
                        "動く動物の範囲にある " + lone.size() + " 個の動物スプライトに critter_home がありません: " + shown
                                + "。"), first);
            }
        }

        /**
         * Checks the activities among the points of interest.
         */
        void activities() {
            final Set<String> seen = new HashSet<>();
            final Set<String> spots = new HashSet<>();
            for (final Placed placed : this.objects.values()) {
                if (placed.layer().name().equals("NPC Spots")) {
                    spots.add(placed.object().name());
                }
            }
            final List<Long> ids = new ArrayList<>(this.objects.keySet());
            ids.sort(null);
            for (final long id : ids) {
                final Placed placed = this.objects.get(id);
                final MapObject object = placed.object();
                if (!placed.layer().name().equals("POI") || !object.type().equals(this.contract.activity().type())) {
                    continue;
                }
                final Place place = placed.place();
                final Map<String, Property> p = properties(object.properties());
                if (object.shape() != ObjectShape.RECTANGLE || object.width() == 0) {
                    this.wrongShape("rectangle", place);
                }
                for (final MapContract.Prop prop : this.contract.activity().required()) {
                    if (!p.containsKey(prop.name())) {
                        this.missing(prop.name(), place, "property");
                    } else {
                        this.value(p.get(prop.name()), prop, place, "property");
                    }
                }
                for (final MapContract.Prop prop : this.contract.activityOptional()) {
                    if (p.containsKey(prop.name())) {
                        this.value(p.get(prop.name()), prop, place, "property");
                    }
                }
                final String name = value(p, "activity");
                if (!seen.add(String.valueOf(name))) {
                    this.add(MapProblem.Severity.ERROR, "activity-twice", text(
                            "The activity " + name + " is named twice.", "Die Aktivität " + name + " ist doppelt.",
                            "アクティビティ " + name + " が重複しています。"), place);
                }
                final String mode = value(p, "mode");
                if (!in(this.contract.activityModes(), mode)) {
                    this.add(MapProblem.Severity.ERROR, "activity-mode", text(
                            "The activity's mode " + mode + " is not take, buy, trade or process.",
                            "Der Modus " + mode + " der Aktivität ist nicht take, buy, trade oder process.",
                            "アクティビティのモード " + mode + " は take、buy、trade、process のいずれでもありません。"),
                            place);
                }
                if ("buy".equals(mode) && !p.containsKey("price")) {
                    this.missing("price", place, "property");
                }
                if (("trade".equals(mode) || "process".equals(mode)) && !p.containsKey("input")) {
                    this.missing("input", place, "property");
                }
                if ("process".equals(mode) && !(p.containsKey("minutes") || p.containsKey("ready_at"))) {
                    this.missing("minutes", place, "property");
                }
                for (final String key : List.of("input", "output")) {
                    if (p.containsKey(key)) {
                        boolean valid = true;
                        for (final String part : p.get(key).value().split(",", -1)) {
                            valid &= COUNTED_ITEM.matcher(strip(part)).matches();
                        }
                        if (!valid) {
                            this.add(MapProblem.Severity.ERROR, "activity-items", text(
                                    key + " is not <item id>=<count>,…", key + " ist nicht <item id>=<anzahl>,…",
                                    key + " は <item id>=<数>,… の形ではありません。"), place);
                        }
                    }
                }
                if (p.containsKey("ready_at") && !p.get("ready_at").value().matches("\\d\\d:\\d\\d")) {
                    this.badText("ready_at", place);
                }
                if (p.containsKey("hours") && !p.get("hours").value().matches("\\d\\d:\\d\\d-\\d\\d:\\d\\d")) {
                    this.badText("hours", place);
                }
                if (p.containsKey("seasons") && !this.seasons(p.get("seasons").value())) {
                    this.badSeasons(p.get("seasons").value(), place);
                }
                if (p.containsKey("npc") && !spots.contains(p.get("npc").value())) {
                    this.missingObject("activity-npc", "npc", p.get("npc").value(), place);
                }
                if (p.containsKey("sprite") && !this.isSprite(p.get("sprite"))) {
                    this.missingObject("activity-sprite", "sprite", p.get("sprite").value(), place);
                }
                if (p.containsKey("steam")) {
                    final Placed steam = this.object(p.get("steam"));
                    if (steam == null || !steam.object().type().equals("steam")) {
                        this.missingObject("activity-steam", "steam", p.get("steam").value(), place);
                    }
                }
            }
        }

        /**
         * Checks the lights layer.
         */
        void lights() {
            final Map<Long, Integer> lamps = new HashMap<>();
            final List<Long> ids = new ArrayList<>(this.objects.keySet());
            ids.sort(null);
            final List<String> styles = new ArrayList<>();
            final Property styleList = this.ref.get("steam.styles");
            if (styleList != null) {
                for (final String style : styleList.value().split(",", -1)) {
                    if (!strip(style).isEmpty()) {
                        styles.add(strip(style));
                    }
                }
            }
            for (final long id : ids) {
                final Placed placed = this.objects.get(id);
                if (!placed.layer().name().equals("Lights")) {
                    continue;
                }
                final MapObject object = placed.object();
                final Place place = placed.place();
                final String type = object.type();
                final MapContract.Kind kind = this.contract.lights().get(type);
                if (kind == null) {
                    this.add(MapProblem.Severity.ERROR, "light-type", text(
                            "A light of the unknown type " + type + ".", "Ein Licht vom unbekannten Typ " + type + ".",
                            "不明な種類のライトです: " + type + "。"), place);
                    continue;
                }
                final String has = object.shape() == ObjectShape.ELLIPSE ? "ellipse"
                        : object.shape() == ObjectShape.POINT ? "point" : "rect";
                final Map<String, Property> p = properties(object.properties());
                final String want;
                if (type.equals("steam")) {
                    final String style = value(p, "style");
                    final List<String> allowed = this.contract.steamShapes().getOrDefault(style == null ? "" : style,
                            List.of("point"));
                    want = allowed.contains(has) ? has : allowed.getFirst();
                    if (!styles.contains(style)) {
                        this.add(MapProblem.Severity.ERROR, "steam-style", text(
                                "The steam style " + style + " is not in steam.styles.",
                                "Der Dampfstil " + style + " steht nicht in steam.styles.",
                                "蒸気のスタイル " + style + " は steam.styles にありません。"), place);
                    } else {
                        for (final String rule : this.contract.steamRules().keySet()) {
                            if (!this.ref.containsKey("steam." + style + "." + rule)) {
                                this.add(MapProblem.Severity.ERROR, "steam-rules", text(
                                        "The steam style " + style + " lacks some of its rules steam." + style + ".*.",
                                        "Dem Dampfstil " + style + " fehlen Regeln steam." + style + ".*.",
                                        "蒸気のスタイル " + style + " に steam." + style + ".* のルールが足りません。"),
                                        place);
                                break;
                            }
                        }
                    }
                    if (!in(this.contract.steamSources(), value(p, "source"))) {
                        this.add(MapProblem.Severity.ERROR, "steam-source", text(
                                "The steam source " + value(p, "source") + " is unknown.",
                                "Die Dampfquelle " + value(p, "source") + " ist unbekannt.",
                                "蒸気の発生源 " + value(p, "source") + " は不明です。"), place);
                    }
                    if (p.containsKey("strength") && isFloat(p.get("strength").value())) {
                        final double strength = toFloat(p.get("strength").value());
                        if (!(strength > 0 && strength <= 1)) {
                            this.add(MapProblem.Severity.ERROR, "steam-strength", text(
                                    "The strength is not in 0 to 1.", "strength liegt nicht in 0..1.",
                                    "strength が 0〜1 の範囲にありません。"), place);
                        }
                    }
                    if (p.containsKey("seasons") && !this.factorSeasons(p.get("seasons").value())) {
                        this.badSeasons(p.get("seasons").value(), place);
                    }
                    if (p.containsKey("target")) {
                        this.target(p.get("target").value(), place);
                    }
                } else {
                    want = switch (kind.shape()) {
                        case "Punkt" -> "point";
                        case "Ellipse" -> "ellipse";
                        default -> "rect";
                    };
                }
                if (!has.equals(want)) {
                    this.wrongShape(want.equals("rect") ? "rectangle" : want, place);
                }
                for (final MapContract.Prop prop : kind.required()) {
                    final Property found = p.get(prop.name());
                    if (found == null) {
                        this.missing(prop.name(), place, "property");
                        continue;
                    }
                    if (!this.value(found, prop, place, "property")) {
                        continue;
                    }
                    final String problem = prop.name().endsWith("gradient") ? gradientProblem(found.value())
                            : prop.name().equals("flicker_wave") ? waveProblem(found.value()) : null;
                    if (problem != null) {
                        this.add(MapProblem.Severity.ERROR, "light-" + (prop.name().endsWith("gradient")
                                ? "gradient" : "wave"), text(
                                prop.name() + " cannot be read: " + problem + ".",
                                prop.name() + " ist nicht lesbar: " + problem + ".",
                                prop.name() + " を読み取れません: " + problem + "。"), place);
                    }
                }
                if (type.equals("lamp") && p.containsKey("sprite")) {
                    final long sprite = this.id(p.get("sprite"));
                    if (!this.sprites.contains(sprite)) {
                        this.missingObject("lamp-sprite", "sprite", p.get("sprite").value(), place);
                    }
                    lamps.merge(sprite, 1, Integer::sum);
                }
                if (type.equals("spot") && p.containsKey("target")) {
                    this.target(p.get("target").value(), place);
                }
                if ((type.equals("window") || type.equals("chimney")) && p.containsKey("building")) {
                    final String building = p.get("building").value();
                    boolean found = false;
                    for (final long sprite : this.sprites) {
                        found |= this.objects.get(sprite).object().name().equals(building);
                    }
                    if (!found) {
                        this.missingObject("light-building", "building", building, place);
                    }
                }
            }
            for (final long sprite : new java.util.TreeSet<>(this.sprites)) {
                final Placed placed = this.objects.get(sprite);
                if (placed.layer().name().equals("YSort Lanterns On")
                        || placed.object().name().contains("lantern_on")) {
                    final int count = lamps.getOrDefault(sprite, 0);
                    if (count != 1) {
                        this.add(MapProblem.Severity.ERROR, "lantern-lamps", text(
                                "This lantern sprite has " + count + " lamps, not one.",
                                "Dieses Laternen-Sprite hat " + count + " Lampen statt einer.",
                                "このランタンのスプライトにはランプが " + count + " 個あります（1 個のはずです）。"),
                                placed.place());
                    }
                }
            }
        }

        /**
         * Checks a target: an object that exists, or a non-empty tile of a named tile layer.
         *
         * @param target the target's text
         * @param place  the object that names it
         */
        private void target(@NotNull final String target, @NotNull final Place place) {
            final Matcher matcher = TARGET.matcher(target);
            if (!matcher.matches()) {
                this.add(MapProblem.Severity.ERROR, "target-unreadable", text(
                        "The target " + target + " cannot be read.", "Das Ziel " + target + " ist nicht lesbar.",
                        "対象 " + target + " を読み取れません。"), place);
            } else if (matcher.group(1) != null) {
                if (!this.objects.containsKey(toInt(matcher.group(1)))) {
                    this.missingObject("target-missing", "target", target, place);
                }
            } else {
                final Layer layer = this.layers.get(matcher.group(2));
                final long x = toInt(matcher.group(3));
                final long y = toInt(matcher.group(4));
                final boolean filled = layer != null && layer.kind() == LayerKind.TILES
                        && x < Integer.MAX_VALUE && y < Integer.MAX_VALUE
                        && this.map.tilesOf(layer.id()).map(grid -> grid.get((int) x, (int) y) != 0).orElse(false);
                if (!filled) {
                    this.missingObject("target-missing", "target", target, place);
                }
            }
        }

        /**
         * Checks a property's Tiled type and value against the contract.
         *
         * @param found the property
         * @param prop  the contract's property
         * @param place the place, or {@code null} for the map
         * @param code  the code's stem, such as {@code map-property}
         * @return {@code true} if the property fits
         */
        private boolean value(@NotNull final Property found,
                              @NotNull final MapContract.Prop prop,
                              @Nullable final Place place,
                              @NotNull final String code) {
            if (!found.type().equals(prop.tiledType())) {
                this.add(MapProblem.Severity.ERROR, code + "-type", text(
                        prop.name() + " is of type " + found.type() + ", not " + prop.tiledType() + ".",
                        prop.name() + " hat den Typ " + found.type() + " statt " + prop.tiledType() + ".",
                        prop.name() + " の型が " + prop.tiledType() + " ではなく " + found.type() + " です。"), place);
                return false;
            }
            final String bad = badValue(prop.type(), found.value());
            if (bad != null) {
                this.add(MapProblem.Severity.ERROR, code + "-value", text(
                        prop.name() + " is no " + bad + ": \"" + found.value() + "\".",
                        prop.name() + " ist kein " + bad + ": \"" + found.value() + "\".",
                        prop.name() + " は " + bad + " ではありません: \"" + found.value() + "\"。"), place);
                return false;
            }
            return true;
        }

        /**
         * Reports a missing property.
         *
         * @param name  the property
         * @param place the place
         * @param code  the code's stem
         */
        private void missing(@NotNull final String name, @NotNull final Place place, @NotNull final String code) {
            this.add(MapProblem.Severity.ERROR, code + "-missing", text(
                    "The property " + name + " is missing.", "Die Eigenschaft " + name + " fehlt.",
                    "プロパティ " + name + " がありません。"), place);
        }

        /**
         * Reports a reference to something that does not exist.
         *
         * @param code  the code
         * @param name  the property that refers
         * @param value what it names
         * @param place the place
         */
        private void missingObject(@NotNull final String code,
                                   @NotNull final String name,
                                   @NotNull final String value,
                                   @NotNull final Place place) {
            this.add(MapProblem.Severity.ERROR, code, text(
                    name + " names " + value + ", which does not exist.",
                    name + " nennt " + value + ", das es nicht gibt.",
                    name + " が指す " + value + " は存在しません。"), place);
        }

        /**
         * Reports a shape other than the one the kind has.
         *
         * @param want  the shape the kind has, in English
         * @param place the place
         */
        private void wrongShape(@NotNull final String want, @NotNull final Place place) {
            final String german = switch (want) {
                case "point" -> "ein Punkt";
                case "ellipse" -> "eine Ellipse";
                case "polygon" -> "ein Polygon";
                default -> "ein Rechteck";
            };
            final String japanese = switch (want) {
                case "point" -> "点";
                case "ellipse" -> "楕円";
                case "polygon" -> "多角形";
                default -> "矩形";
            };
            this.add(MapProblem.Severity.ERROR, "shape", text("This kind of object is a " + want + ".",
                    "Diese Art von Objekt ist " + german + ".", "この種類のオブジェクトは" + japanese + "です。"), place);
        }

        /**
         * Reports a text that does not have its form.
         *
         * @param name  the property
         * @param place the place
         */
        private void badText(@NotNull final String name, @NotNull final Place place) {
            this.add(MapProblem.Severity.ERROR, "property-form", text(name + " does not have its form.",
                    name + " hat nicht seine Form.", name + " の形式が正しくありません。"), place);
        }

        /**
         * Reports seasons that are not the game's.
         *
         * @param value the seasons
         * @param place the place
         */
        private void badSeasons(@NotNull final String value, @NotNull final Place place) {
            final String allowed = String.join(",", this.contract.forageSeasons());
            this.add(MapProblem.Severity.ERROR, "seasons", text(
                    "The seasons " + value + " are not among " + allowed + ".",
                    "Die Jahreszeiten " + value + " sind nicht unter " + allowed + ".",
                    "季節 " + value + " は " + allowed + " に含まれません。"), place);
        }

        /**
         * Reports a tileset the rules name that cannot be read.
         *
         * @param what      what the tileset is for
         * @param exception why
         * @param place     the place
         */
        private void unreadableTileset(@NotNull final String what,
                                       @NotNull final IllegalArgumentException exception,
                                       @NotNull final Place place) {
            this.add(MapProblem.Severity.ERROR, "tileset-unreadable", text(
                    "The tileset of " + what + " cannot be checked: " + exception.getMessage(),
                    "Das Tileset von " + what + " ist nicht prüfbar: " + exception.getMessage(),
                    what + " のタイルセットを確認できません: " + exception.getMessage()), place);
        }

        /**
         * Tells whether seasons are a list of the game's seasons.
         *
         * @param value the comma-separated seasons
         * @return {@code true} if each is one of the game's
         */
        private boolean seasons(@NotNull final String value) {
            for (final String season : value.split(",", -1)) {
                if (!season.isEmpty() && !this.contract.forageSeasons().contains(season)) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Tells whether seasons with factors, {@code season:factor,…}, read.
         *
         * @param value the text
         * @return {@code true} if each part is a season of the game and a number
         */
        private boolean factorSeasons(@NotNull final String value) {
            for (final String part : value.split(",", -1)) {
                final String[] pieces = part.split(":", -1);
                if (pieces.length != 2 || !isFloat(pieces[1])
                        || !this.contract.forageSeasons().contains(strip(pieces[0]))) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Tells whether a polygon's corners lie on tile corners, at least four, and optionally whether its edges are
         * straight.
         *
         * @param object   the polygon
         * @param straight whether slanted edges count against it too
         * @return {@code true} if it lies on the grid
         */
        private boolean onGrid(@NotNull final MapObject object, final boolean straight) {
            final List<Point> points = object.points();
            final int tileWidth = this.map.head().tileWidth();
            final int tileHeight = this.map.head().tileHeight();
            if (points.size() < 4) {
                return false;
            }
            for (final Point point : points) {
                if ((object.x() + point.x()) % tileWidth != 0 || (object.y() + point.y()) % tileHeight != 0) {
                    return false;
                }
            }
            return !straight || this.straight(object);
        }

        /**
         * Tells whether every edge of a polygon is horizontal or vertical.
         *
         * @param object the polygon
         * @return {@code true} if no edge is slanted
         */
        private boolean straight(@NotNull final MapObject object) {
            final List<Point> points = object.points();
            for (int index = 0; index < points.size(); index++) {
                final Point a = points.get(index);
                final Point b = points.get((index + 1) % points.size());
                if (a.x() != b.x() && a.y() != b.y()) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Tells whether an object property names a tile object.
         *
         * @param property the property
         * @return {@code true} if it does
         */
        private boolean isSprite(@NotNull final Property property) {
            return this.sprites.contains(this.id(property));
        }

        /**
         * Returns the object a property names.
         *
         * @param property the property
         * @return the object, or {@code null}
         */
        @Nullable
        private Placed object(@NotNull final Property property) {
            return this.objects.get(this.id(property));
        }

        /**
         * Reads the Tiled id a property names.
         *
         * @param property the property
         * @return the id, or -1 if it is no integer
         */
        private long id(@NotNull final Property property) {
            try {
                return toInt(property.value());
            } catch (final NumberFormatException exception) {
                return -1;
            }
        }

        /**
         * Finds a tileset of the project by the path a rule names it by.
         *
         * @param path the path, relative to the map
         * @return the tileset
         * @throws IllegalArgumentException if the project has no tileset of that name the person sees
         */
        @NotNull
        private Tileset tileset(@NotNull final String path) {
            return this.context.tilesetAt(path).orElseThrow(() -> new IllegalArgumentException(
                    "the project has no tileset " + path));
        }

        /**
         * Returns the image name of every tile of the map's collection tilesets, by gid.
         *
         * @return the names, without their extension
         */
        @NotNull
        private Map<Long, String> imageNames() {
            final Map<Long, String> names = new HashMap<>();
            for (final TilesetUse use : this.map.head().tilesets()) {
                final Optional<Tileset> tileset = this.context.tileset(use);
                if (tileset.isEmpty()) {
                    continue;
                }
                for (final Tile tile : tileset.get().tiles()) {
                    tile.image().ifPresent(image -> {
                        final String file = image.source().substring(image.source().lastIndexOf('/') + 1);
                        names.put((long) use.firstGid() + tile.id(), file.length() >= 4
                                ? file.substring(0, file.length() - 4) : "");
                    });
                }
            }
            return names;
        }

        /**
         * Adds a problem.
         *
         * @param severity the severity
         * @param code     the code
         * @param message  the words
         * @param place    the place, or {@code null} for the map
         */
        private void add(@NotNull final MapProblem.Severity severity,
                         @NotNull final String code,
                         @NotNull final LocalizedText message,
                         @Nullable final Place place) {
            MapProblem problem = MapProblem.of(severity, code, message);
            if (place != null && place.objectId() != null && place.object() != null) {
                problem = problem.onObject(place.layer().id(), place.objectId()).atCell(this.cellOf(place.object()));
            } else if (place != null) {
                problem = problem.onLayer(place.layer().id());
            }
            this.problems.add(problem.from(Glazz2dModule.ID.value()));
        }

        /**
         * Returns the cell an object lies on, by its position.
         *
         * @param object the object
         * @return the cell
         */
        @NotNull
        private CellPoint cellOf(@NotNull final MapObject object) {
            final int width = Math.max(1, this.map.head().tileWidth());
            final int height = Math.max(1, this.map.head().tileHeight());
            final double y = object.gid() != 0 ? object.y() - 1 : object.y();
            return new CellPoint((int) Math.floor(object.x() / width), (int) Math.floor(y / height));
        }

        /**
         * Reads a required rule.
         *
         * @param rules the rules
         * @param name  the rule
         * @return its value
         * @throws IllegalArgumentException if it is missing
         */
        @NotNull
        private static String required(@NotNull final Map<String, Property> rules, @NotNull final String name) {
            final Property property = rules.get(name);
            if (property == null) {
                throw new IllegalArgumentException(name + " is missing");
            }
            return property.value();
        }

        /**
         * Returns a property's value.
         *
         * @param properties the properties
         * @param name       the property
         * @return the value, or {@code null}
         */
        @Nullable
        private static String value(@NotNull final Map<String, Property> properties, @NotNull final String name) {
            final Property property = properties.get(name);
            return property == null ? null : property.value();
        }

        /**
         * Counts the rows of an animal's tileset whose tile, {@code row * stride + local}, has no animation, as the
         * game's validator counts them, without asking about rows no animated tile can be in.
         *
         * <p>Every row's tile beyond the largest animated id, or below 0, is missing; so only the rows up to that id
         * are looked at, at most as many as there are animated tiles' ids, whatever the row count says.
         *
         * @param animated the ids of the animated tiles
         * @param rows     the rows the rules name
         * @param stride   the tiles per row
         * @param local    the tile in the row
         * @return the rows without the animation
         */
        static long missingRows(@NotNull final Set<Integer> animated,
                                final long rows,
                                final long stride,
                                final long local) {
            if (rows <= 0) {
                return 0;
            }
            if (stride == 0) {
                return local >= 0 && local <= Integer.MAX_VALUE && animated.contains((int) local) ? 0 : rows;
            }
            final long largest = animated.stream().mapToLong(Integer::longValue).max().orElse(-1);
            final long reachable;
            if (stride > 0) {
                reachable = largest < local ? 0 : Math.min(rows, (largest - local) / stride + 1);
            } else {
                reachable = local < 0 ? 0 : Math.min(rows, local / -stride + 1);
            }
            long found = 0;
            for (long row = 0; row < reachable; row++) {
                final long tile = local + row * stride;
                if (tile >= 0 && tile <= Integer.MAX_VALUE && animated.contains((int) tile)) {
                    found++;
                }
            }
            return rows - found;
        }

        /**
         * Tells whether a value is one of a set, a missing value being none of them; the contract's sets refuse to
         * be asked for {@code null}.
         *
         * @param set   the set
         * @param value the value, or {@code null}
         * @return {@code true} if the value is present and in the set
         */
        private static boolean in(@NotNull final java.util.Collection<String> set, @Nullable final String value) {
            return value != null && set.contains(value);
        }

        /**
         * Returns the ids of a tileset's animated tiles.
         *
         * @param tileset the tileset
         * @return the ids
         */
        @NotNull
        private static Set<Integer> animated(@NotNull final Tileset tileset) {
            final Set<Integer> ids = new HashSet<>();
            for (final Tile tile : tileset.tiles()) {
                if (!tile.animation().isEmpty()) {
                    ids.add(tile.id());
                }
            }
            return ids;
        }

        /**
         * Puts a shape of the contract's words into English.
         *
         * @param shape the contract's word
         * @return the English word
         */
        @NotNull
        private static String english(@NotNull final String shape) {
            return switch (shape) {
                case "Punkt" -> "point";
                case "Ellipse" -> "ellipse";
                case "Polygon" -> "polygon";
                default -> "rectangle";
            };
        }
    }

    /**
     * Where a problem lies: a layer, and an object of it.
     *
     * @param layer    the layer
     * @param objectId the object's stable id, or {@code null} for the layer
     * @param object   the object, or {@code null} for the layer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Place(@NotNull Layer layer, @Nullable String objectId, @Nullable MapObject object) {
    }

    /**
     * An object with its layer and stable id.
     *
     * @param layer  the layer
     * @param id     the object's stable id
     * @param object the object
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Placed(@NotNull Layer layer, @NotNull String id, @NotNull MapObject object) {

        /**
         * Returns the object's place.
         *
         * @return the place
         */
        @NotNull
        Place place() {
            return new Place(this.layer, this.id, this.object);
        }
    }
}
