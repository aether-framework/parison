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

package de.splatgames.parison.map.service;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.extension.MapCheck;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.extension.PassageKind;
import de.splatgames.parison.map.api.extension.PropertyContract;
import de.splatgames.parison.map.api.extension.TileDataKind;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.map.api.schema.SchemaField;
import de.splatgames.parison.map.api.schema.SchemaProblem;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tile;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.extension.Contributed;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The problems of one map, as {@link de.splatgames.parison.map.api.Maps#problems(String)} answers them.
 *
 * <p>In this order: the properties of objects against their contributed kind's schema, or, for an object whose class
 * names no kind, against the project's Tiled class of that name; layer roles on layers of kinds they do not allow, and
 * on more layers than they allow; the properties of the map, its layers, its tilesets and their tiles against the
 * contributed contracts and roles; tile data kept in properties against its kind's schema; two locations of one kind
 * with one name; an object whose stable id an earlier layer's object has too ({@code duplicate-object-id}, a
 * {@link MapProblem.Severity#WARNING} on the later object, since a location names an object by the map and its
 * id alone and resolves to the first); the kinds' own checks; and the contributed checks of whole maps. A schema's
 * problem becomes a {@link MapProblem.Severity#WARNING} named {@code schema-<code>} whose message starts with the
 * property's label, or its path where the schema gives the field no label. A passage object that a two-way passage
 * leads to is not asked for its own target, since the way leads back from it already. The answer is sorted stably by
 * source, the Map module's own first.
 *
 * <p>Instances are confined to the use of the service that made them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapChecks {

    /**
     * How many characters of a property path a message quotes.
     */
    private static final int QUOTED = 60;

    /**
     * The map.
     */
    @NotNull
    private final ServiceMap map;

    /**
     * The project's Tiled types, if the project has some.
     */
    @Nullable
    private final ProjectTypes types;

    /**
     * The problems found so far.
     */
    @NotNull
    private final List<MapProblem> problems = new ArrayList<>();

    /**
     * The schemas of the project's classes, by class name; empty where the types hold no such class.
     */
    @NotNull
    private final Map<String, Optional<PropertySchema>> classes = new HashMap<>();

    /**
     * The ids of the map's objects that a two-way passage leads to; a passage among them needs no target of its own,
     * since the way leads back from it already.
     */
    @NotNull
    private final Set<String> ledBackTo;

    /**
     * Prepares the checks of a map.
     *
     * @param map       the map
     * @param types     the project's Tiled types, or {@code null}
     * @param ledBackTo the ids of the map's objects that a two-way passage leads to
     */
    MapChecks(@NotNull final ServiceMap map, @Nullable final ProjectTypes types,
              @NotNull final Set<String> ledBackTo) {
        this.map = map;
        this.types = types;
        this.ledBackTo = Set.copyOf(ledBackTo);
    }

    /**
     * Runs every check.
     *
     * @return the problems, sorted by source with the Map module's first
     */
    @NotNull
    List<MapProblem> run() {
        final TileMap tiles = this.map.map();
        final MapExtensions extensions = this.map.extensions();
        final Map<String, Map<String, Integer>> namesByKind = new LinkedHashMap<>();
        final Set<String> ids = new HashSet<>();
        for (final Layer layer : tiles.head().allLayers()) {
            if (layer.kind() != LayerKind.OBJECTS) {
                continue;
            }
            final List<Map.Entry<String, MapObject>> objects = new ArrayList<>(tiles.objectsOf(layer.id())
                    .map(set -> set.objects().entrySet()).orElse(Set.of()));
            objects.sort(Comparator.comparing(entry -> entry.getValue().order()));
            for (final Map.Entry<String, MapObject> entry : objects) {
                if (!ids.add(entry.getKey())) {
                    this.problems.add(MapProblem.of(MapProblem.Severity.WARNING, "duplicate-object-id", text(
                            "An object on an earlier layer of this map has the same id; places and references name "
                                    + "that one.",
                            "Ein Objekt auf einer früheren Ebene dieser Karte hat dieselbe ID; Orte und Verweise "
                                    + "meinen jenes.",
                            "このマップの前のレイヤーに同じ ID のオブジェクトがあります。場所と参照はそちらを指します。"))
                            .onObject(layer.id(), entry.getKey()));
                }
                this.checkObject(layer, entry.getKey(), entry.getValue(), namesByKind);
            }
        }
        this.checkRoles(tiles);
        this.checkContracts(tiles);
        for (final Contributed<MapCheck> check : extensions.checks()) {
            check.call(contribution -> contribution.check(this.map)).ifPresent(found -> found.forEach(problem ->
                    this.problems.add(problem.from(check.contributor().value()))));
        }
        final List<MapProblem> sorted = new ArrayList<>(this.problems);
        sorted.sort(Comparator.comparing((MapProblem problem) -> !problem.source().equals(MapApi.ID.value()))
                .thenComparing(MapProblem::source));
        return List.copyOf(sorted);
    }

    /**
     * Checks one object: its schema, its kind's check, and its name among the locations of its kind.
     *
     * @param layer       the object's layer
     * @param id          the object's stable id
     * @param object      the object
     * @param namesByKind the names of the location kinds' objects seen so far, by kind id, with how often
     */
    private void checkObject(@NotNull final Layer layer,
                             @NotNull final String id,
                             @NotNull final MapObject object,
                             @NotNull final Map<String, Map<String, Integer>> namesByKind) {
        final Optional<Contributed<ObjectKind>> kind = this.map.extensions().kindOf(object);
        if (kind.isPresent()) {
            final String contributor = kind.get().contributor().value();
            final PropertySchema schema = kind.get().extension().schema();
            final Set<String> ledBack = this.ledBackTo.contains(id) ? this.targetsOf(kind.get()) : Set.of();
            for (final SchemaProblem problem : schema.check(object.properties())) {
                if (!(problem.code().equals("required") && ledBack.contains(problem.field()))) {
                    this.problems.add(this.schemaProblem(schema, problem, contributor).onObject(layer.id(), id));
                }
            }
            kind.get().call(contribution -> contribution.check().map(check -> check.check(object, this.map.map()))
                    .orElse(List.of())).ifPresent(found -> found.forEach(problem -> this.problems.add(problem
                    .onObject(layer.id(), id).from(contributor))));
            if (kind.get().extension().location() && !object.name().isEmpty()) {
                final int seen = namesByKind.computeIfAbsent(ObjectKind.idOf(kind.get()), ignored ->
                        new HashMap<>()).merge(object.name(), 1, Integer::sum);
                if (seen == 2) {
                    this.problems.add(MapProblem.of(MapProblem.Severity.INFO, "duplicate-location-name", text(
                            "Another " + quote(kind.get().extension().displayName().text()) + " on this map is "
                                    + "named \"" + quote(object.name()) + "\" too.",
                            "Ein weiteres Objekt der Art " + quote(kind.get().extension().displayName().in("de"))
                                    + " auf dieser Karte heißt ebenfalls „" + quote(object.name()) + "“.",
                            "このマップには同じ名前「" + quote(object.name()) + "」の"
                                    + quote(kind.get().extension().displayName().in("ja")) + "が他にもあります。"))
                            .onObject(layer.id(), id));
                }
            }
            return;
        }
        if (!object.type().isEmpty() && this.types != null) {
            final Optional<PropertySchema> schema = this.classes.computeIfAbsent(object.type(), name ->
                    PropertySchema.of(this.types, name));
            schema.ifPresent(found -> this.schemaProblems(found, object.properties(), MapApi.ID.value())
                    .forEach(problem -> this.problems.add(problem.onObject(layer.id(), id))));
        }
    }

    /**
     * Checks the layer roles: the kinds they allow, how many layers have each, and their schemas.
     *
     * @param tiles the map
     */
    private void checkRoles(@NotNull final TileMap tiles) {
        final MapExtensions extensions = this.map.extensions();
        final Map<String, Integer> counts = new HashMap<>();
        for (final Layer layer : tiles.head().allLayers()) {
            final Optional<String> roleId = extensions.roleOf(tiles.head(), layer);
            if (roleId.isEmpty()) {
                continue;
            }
            final LayerRole role = extensions.roles().get(roleId.get());
            final String source = extensions.roleContributor(roleId.get());
            final String name = quote(role.displayName().text());
            if (!role.layerKinds().contains(layer.kind())) {
                this.problems.add(MapProblem.of(MapProblem.Severity.WARNING, "role-layer-kind", text(
                        "A layer of this kind cannot be " + name + ".",
                        "Eine Ebene dieser Art kann nicht " + quote(role.displayName().in("de")) + " sein.",
                        "この種類のレイヤーは「" + quote(role.displayName().in("ja")) + "」にできません。"))
                        .onLayer(layer.id()).from(source));
            }
            final int count = counts.merge(roleId.get(), 1, Integer::sum);
            if (role.maxPerMap() > 0 && count > role.maxPerMap()) {
                this.problems.add(MapProblem.of(MapProblem.Severity.WARNING, "role-too-many", text(
                        "A map has at most " + role.maxPerMap() + " layers of " + name + ".",
                        "Eine Karte hat höchstens " + role.maxPerMap() + " Ebenen der Rolle "
                                + quote(role.displayName().in("de")) + ".",
                        "「" + quote(role.displayName().in("ja")) + "」のレイヤーは 1 枚のマップに最大 "
                                + role.maxPerMap() + " 枚です。")).onLayer(layer.id()).from(source));
            }
            this.schemaProblems(role.schema(), layer.properties(), source).forEach(problem ->
                    this.problems.add(problem.onLayer(layer.id())));
        }
    }

    /**
     * Checks the map's, layers', tilesets' and tiles' properties against the contracts, and tile data kept in
     * properties against its kinds.
     *
     * @param tiles the map
     */
    private void checkContracts(@NotNull final TileMap tiles) {
        final MapExtensions extensions = this.map.extensions();
        final List<Tileset> tilesets = new ArrayList<>();
        for (final TilesetUse use : tiles.head().tilesets()) {
            this.map.tileset(use).ifPresent(tilesets::add);
        }
        for (final Contributed<PropertyContract> contribution : extensions.contracts()) {
            final PropertyContract contract = contribution.extension();
            final String source = contribution.contributor().value();
            switch (contract.target()) {
                case MAP -> this.problems.addAll(this.schemaProblems(contract.schema(), tiles.head().properties(),
                        source));
                case LAYER -> {
                    for (final Layer layer : tiles.head().allLayers()) {
                        if (contract.appliesToLayer(layer.kind(), extensions.roleOf(tiles.head(), layer))) {
                            this.schemaProblems(contract.schema(), layer.properties(), source).forEach(problem ->
                                    this.problems.add(problem.onLayer(layer.id())));
                        }
                    }
                }
                case TILESET -> tilesets.forEach(tileset -> this.problems.addAll(this.prefixed(this.schemaProblems(
                        contract.schema(), tileset.properties(), source), tileset.name())));
                case TILE -> tilesets.forEach(tileset -> tileset.tiles().forEach(tile -> this.problems.addAll(
                        this.prefixed(this.schemaProblems(contract.schema(), tile.properties(), source),
                                tileset.name() + " #" + tile.id()))));
                default -> throw new IllegalStateException("Unknown contract target " + contract.target());
            }
        }
        for (final Contributed<TileDataKind> contribution : extensions.tileData()) {
            final TileDataKind kind = contribution.extension();
            if (kind.form() != TileDataKind.Form.PROPERTIES || kind.schema().fields().isEmpty()) {
                continue;
            }
            for (final Tileset tileset : tilesets) {
                for (final Tile tile : tileset.tiles()) {
                    this.problems.addAll(this.prefixed(this.schemaProblems(kind.schema(), tile.properties(),
                            contribution.contributor().value()), tileset.name() + " #" + tile.id()));
                }
            }
        }
    }

    /**
     * Turns a schema's problems into map problems.
     *
     * @param schema     the schema
     * @param properties the properties
     * @param source     the module that contributed the schema
     * @return the problems, without a place
     */
    @NotNull
    private List<MapProblem> schemaProblems(@NotNull final PropertySchema schema,
                                            @NotNull final List<Property> properties,
                                            @NotNull final String source) {
        final List<MapProblem> result = new ArrayList<>();
        for (final SchemaProblem problem : schema.check(properties)) {
            result.add(this.schemaProblem(schema, problem, source));
        }
        return result;
    }

    /**
     * Turns one of a schema's problems into a map problem whose message starts with the property as people know it:
     * by its label where the schema gives the field one, else by its path.
     *
     * @param schema  the schema
     * @param problem the problem
     * @param source  the module that contributed the schema
     * @return the problem, without a place
     */
    @NotNull
    private MapProblem schemaProblem(@NotNull final PropertySchema schema,
                                     @NotNull final SchemaProblem problem,
                                     @NotNull final String source) {
        final Optional<LocalizedText> label = schema.field(problem.field()).flatMap(SchemaField::label);
        final String path = quote(problem.field());
        final String en = label.map(found -> quote(found.text())).orElse(path);
        final String de = label.map(found -> quote(found.in("de"))).orElse(path);
        final String ja = label.map(found -> quote(found.in("ja"))).orElse(path);
        return MapProblem.of(MapProblem.Severity.WARNING, "schema-" + problem.code(),
                text(en + ": " + problem.message().text(), de + ": " + problem.message().in("de"),
                        ja + ": " + problem.message().in("ja"))).from(source);
    }

    /**
     * Returns the properties that hold the targets of the passage kinds an object kind has.
     *
     * @param kind the object kind
     * @return the properties' names
     */
    @NotNull
    private Set<String> targetsOf(@NotNull final Contributed<ObjectKind> kind) {
        final String id = ObjectKind.idOf(kind);
        final Set<String> targets = new HashSet<>();
        for (final Contributed<PassageKind> passage : this.map.extensions().passages()) {
            if (passage.extension().objectKind().equals(id)) {
                targets.add(passage.extension().targetProperty());
            }
        }
        return targets;
    }

    /**
     * Puts a place before the messages of problems that have no layer or object to name it.
     *
     * @param found the problems
     * @param place what they are about, such as a tileset's name
     * @return the problems with the place in their messages
     */
    @NotNull
    private List<MapProblem> prefixed(@NotNull final List<MapProblem> found, @NotNull final String place) {
        final String quoted = quote(place);
        final Function<String, String> before = message -> clip(quoted + " › " + message);
        return found.stream().map(problem -> new MapProblem(problem.severity(), problem.code(), LocalizedText.of(
                before.apply(problem.message().text()), Map.of("de", before.apply(problem.message().in("de")), "ja",
                        before.apply(problem.message().in("ja")))), problem.layer(), problem.object(), problem.cell(),
                problem.source())).toList();
    }

    /**
     * Makes a message in three languages, each cut to the length a localized text allows.
     *
     * @param english  the English text
     * @param german   the German text
     * @param japanese the Japanese text
     * @return the message
     */
    @NotNull
    private static LocalizedText text(@NotNull final String english,
                                      @NotNull final String german,
                                      @NotNull final String japanese) {
        return LocalizedText.of(clip(english), Map.of("de", clip(german), "ja", clip(japanese)));
    }

    /**
     * Cuts a message to the length a localized text allows.
     *
     * @param message the message
     * @return the message, ending in an ellipsis where it was cut
     */
    @NotNull
    private static String clip(@NotNull final String message) {
        return message.length() <= LocalizedText.MAX_LENGTH ? message
                : message.substring(0, LocalizedText.MAX_LENGTH - 1) + "…";
    }

    /**
     * Makes a name safe to quote in a message.
     *
     * @param name the name
     * @return the name without control characters, cut to {@value #QUOTED} characters
     */
    @NotNull
    private static String quote(@NotNull final String name) {
        final StringBuilder safe = new StringBuilder();
        name.codePoints().limit(QUOTED).forEach(point -> safe.appendCodePoint(Character.isISOControl(point) ? ' '
                : point));
        final String result = safe.toString().strip();
        return result.isEmpty() ? "?" : result;
    }
}
