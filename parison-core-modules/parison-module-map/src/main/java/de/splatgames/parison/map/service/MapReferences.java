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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.extension.PropertyContract;
import de.splatgames.parison.map.api.extension.TileDataKind;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.map.api.schema.SchemaField;
import de.splatgames.parison.map.api.schema.ValueType;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceFinder;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Finds the references the properties of maps and tilesets hold, as the schemas of the installed modules describe them,
 * and the locations the project types give as default values.
 *
 * <p>A property is a name and a text. That {@code character} on a placement names a character is written in the schema
 * of the contributed object kind, so a {@link ValueType#REFERENCE} and a {@link ValueType#MAP} field of every schema
 * that describes the properties is a reference of the field's kind, inside classes and lists as well. Locations mark
 * themselves by their form, {@code <map>#<object>}, wherever they stand.
 *
 * <p>The schemas are those of the object kinds for the objects of a map, of the property contracts for maps, layers,
 * tilesets and tiles, of the layer roles for layers, and of the tile data kept in properties for tiles.
 *
 * <p>The contributions are put in order once for all the pieces of a document, which share one {@link Extensions};
 * the tiles and data cells of a map, which hold no references, do not read them at all. The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapReferences {

    /**
     * The field of a map, layer, object, tileset or tile that holds its properties.
     */
    private static final String PROPERTIES = "properties";

    /**
     * The codec of a map's head, derived from the record as the document type's is.
     */
    @NotNull
    private static final Codec<MapHead> HEAD = RecordCodecs.derive(MapHead.class);

    /**
     * Finds the references in a map's head and in its objects.
     */
    @NotNull
    public static final ReferenceFinder MAP = MapReferences::ofMap;

    /**
     * Finds the references in a tileset.
     */
    @NotNull
    public static final ReferenceFinder TILESET = (part, content, extensions) -> {
        final List<FoundReference> found = new ArrayList<>();
        tileset(content, "", read(extensions), found);
        return List.copyOf(found);
    };

    /**
     * References from a default value of the project types to a location, {@code core.map/default-location}, with the
     * target of a {@link MapApi#LOCATION_KIND}. A kind of its own, because a default value only follows its place, as
     * into an imported copy: it keeps nobody from deleting the place, since the types are not edited in Parison and
     * the person could not let go of it.
     */
    @NotNull
    public static final ReferenceKind DEFAULT_LOCATION_KIND = ReferenceKind.of(MapApi.ID, "default-location",
            LocalizedText.of("Default location", Map.of("de", "Vorgegebener Ort", "ja", "既定の場所")));

    /**
     * Finds the locations among the default values of the project types' members, which are stored as the plain values
     * of a project file and so carry no mark of their own, as {@link #DEFAULT_LOCATION_KIND}.
     */
    @NotNull
    public static final ReferenceFinder TYPES = (part, content, extensions) -> {
        final List<FoundReference> found = new ArrayList<>();
        each(content.path("types"), "/types", (type, path) -> {
            members(type.path("members"), path + "/members", found);
        });
        return List.copyOf(found);
    };

    /**
     * The contributions read last. The pieces of a document are asked for one after the other, so the last is the one
     * wanted next; held weakly, so nothing of a stopped module stays behind.
     */
    @NotNull
    private static volatile WeakReference<MapExtensions> last = new WeakReference<>(null);

    /**
     * Prevents instantiation; the class only holds the finders.
     */
    private MapReferences() {
    }

    /**
     * Finds the references in one piece of a map.
     *
     * @param part       the part, or empty for the head
     * @param content    the piece
     * @param extensions the contributions
     * @return the references
     */
    @NotNull
    @Unmodifiable
    private static List<FoundReference> ofMap(@NotNull final Optional<PartKey> part,
                                              @NotNull final JsonNode content,
                                              @NotNull final Extensions extensions) {
        final List<FoundReference> found = new ArrayList<>();
        if (part.isEmpty()) {
            head(content, read(extensions), found);
        } else if (part.get().kind().equals(MapApi.OBJECTS.name())) {
            final MapExtensions modules = read(extensions);
            for (final Map.Entry<String, JsonNode> object : content.properties()) {
                modules.kindOf(object.getValue().path("type").asString("")).map(Contributed::extension)
                        .map(ObjectKind::schema).filter(MapReferences::refers).ifPresent(schema -> properties(schema,
                                object.getValue().path(PROPERTIES), "/" + escape(object.getKey()) + "/" + PROPERTIES,
                                found));
            }
        }
        return List.copyOf(found);
    }

    /**
     * Returns the contributions in the order the Map module reads them, made once for one set of contributions.
     *
     * @param extensions the contributions
     * @return what they contribute to the Map module
     */
    @NotNull
    private static MapExtensions read(@NotNull final Extensions extensions) {
        final MapExtensions known = last.get();
        if (known != null && known.holds(extensions)) {
            return known;
        }
        final MapExtensions modules = new MapExtensions(extensions);
        last = new WeakReference<>(modules);
        return modules;
    }

    /**
     * Finds the references in a map's head: in the map's properties, its layers' and its embedded tilesets'.
     *
     * @param head    the head
     * @param modules the contributions
     * @param found   receives the references
     */
    private static void head(@NotNull final JsonNode head,
                             @NotNull final MapExtensions modules,
                             @NotNull final List<FoundReference> found) {
        for (final Contributed<PropertyContract> contract : modules.contracts()) {
            if (contract.extension().target() == PropertyContract.Target.MAP) {
                properties(contract.extension().schema(), head.path(PROPERTIES), "/" + PROPERTIES, found);
            }
        }
        each(head.path("tilesets"), "/tilesets", (use, path) -> {
            if (use.path("embedded").isObject()) {
                tileset(use.path("embedded"), path + "/embedded", modules, found);
            }
        });
        final List<PropertyContract> contracts = modules.contracts().stream().map(Contributed::extension)
                .filter(contract -> contract.target() == PropertyContract.Target.LAYER && refers(contract.schema()))
                .toList();
        if (contracts.isEmpty() && modules.roles().values().stream().map(LayerRole::schema)
                .noneMatch(MapReferences::refers)) {
            return;
        }
        HEAD.parse(JsonNodeOps.INSTANCE, head).result().ifPresent(read -> layers(read, read.layers(),
                head.path("layers"), "/layers", modules, contracts, found));
    }

    /**
     * Finds the references in the properties of layers and of the layers inside them.
     *
     * @param head      the map's head, which says what a layer's name means on the map
     * @param layers    the layers
     * @param stored    the layers as they are stored, in the same order
     * @param path      the path of the stored list
     * @param modules   the contributions
     * @param contracts the contracts for layers whose schemas hold references
     * @param found     receives the references
     */
    private static void layers(@NotNull final MapHead head,
                               @NotNull final List<Layer> layers,
                               @NotNull final JsonNode stored,
                               @NotNull final String path,
                               @NotNull final MapExtensions modules,
                               @NotNull final List<PropertyContract> contracts,
                               @NotNull final List<FoundReference> found) {
        for (int index = 0; index < layers.size(); index++) {
            final Layer layer = layers.get(index);
            final JsonNode node = stored.path(index);
            final String at = path + "/" + index;
            final Optional<String> role = modules.roleOf(head, layer);
            role.map(modules.roles()::get).map(LayerRole::schema).ifPresent(schema -> properties(schema,
                    node.path(PROPERTIES), at + "/" + PROPERTIES, found));
            for (final PropertyContract contract : contracts) {
                if (contract.appliesToLayer(layer.kind(), role)) {
                    properties(contract.schema(), node.path(PROPERTIES), at + "/" + PROPERTIES, found);
                }
            }
            layers(head, layer.layers(), node.path("layers"), at + "/layers", modules, contracts, found);
        }
    }

    /**
     * Finds the references in a tileset's properties and its tiles'.
     *
     * @param tileset the tileset
     * @param path    its path
     * @param modules the contributions
     * @param found   receives the references
     */
    private static void tileset(@NotNull final JsonNode tileset,
                                @NotNull final String path,
                                @NotNull final MapExtensions modules,
                                @NotNull final List<FoundReference> found) {
        final List<PropertySchema> tiles = new ArrayList<>();
        for (final Contributed<PropertyContract> contribution : modules.contracts()) {
            final PropertyContract contract = contribution.extension();
            if (contract.target() == PropertyContract.Target.TILESET) {
                properties(contract.schema(), tileset.path(PROPERTIES), path + "/" + PROPERTIES, found);
            } else if (contract.target() == PropertyContract.Target.TILE && refers(contract.schema())) {
                tiles.add(contract.schema());
            }
        }
        modules.tileData().stream().map(Contributed::extension)
                .filter(kind -> kind.form() == TileDataKind.Form.PROPERTIES).map(TileDataKind::schema)
                .filter(MapReferences::refers).forEach(tiles::add);
        if (!tiles.isEmpty()) {
            each(tileset.path("tiles"), path + "/tiles", (tile, at) -> {
                tiles.forEach(schema -> properties(schema, tile.path(PROPERTIES), at + "/" + PROPERTIES, found));
            });
        }
    }

    /**
     * Finds the references in a list of properties a schema describes.
     *
     * @param schema     the schema
     * @param properties the stored list
     * @param path       the list's path
     * @param found      receives the references
     */
    private static void properties(@NotNull final PropertySchema schema,
                                   @NotNull final JsonNode properties,
                                   @NotNull final String path,
                                   @NotNull final List<FoundReference> found) {
        each(properties, path, (property, at) -> {
            schema.field(property.path("name").asString("")).ifPresent(field -> value(field, property, at, found));
        });
    }

    /**
     * Finds the references in one property, or in one item of a list.
     *
     * @param field    the field that describes it
     * @param property the property or item
     * @param path     its path
     * @param found    receives the references
     */
    private static void value(@NotNull final SchemaField field,
                              @NotNull final JsonNode property,
                              @NotNull final String path,
                              @NotNull final List<FoundReference> found) {
        final String value = property.path("value").asString("");
        switch (field.type()) {
            case REFERENCE -> {
                if (!value.isBlank()) {
                    found.add(new FoundReference(field.reference().orElseThrow(), value, null, path));
                }
            }
            case MAP -> {
                if (!value.isBlank()) {
                    found.add(new FoundReference(MapApi.MAP_KIND.id(), value, null, path));
                }
            }
            case CLASS -> field.members().ifPresent(members -> properties(members, property.path("members"),
                    path + "/members", found));
            case LIST -> field.item().ifPresent(item -> each(property.path("items"), path + "/items", (next, at) -> {
                value(item, next, at, found);
            }));
            default -> {
                // A value of its own, or a location, which the property's codec marks.
            }
        }
    }

    /**
     * Finds the locations in the values of a type's members, or of the members of a class value.
     *
     * @param members the stored list
     * @param path    its path
     * @param found   receives the references
     */
    private static void members(@NotNull final JsonNode members,
                                @NotNull final String path,
                                @NotNull final List<FoundReference> found) {
        each(members, path, (member, at) -> defaultValue(member.path("value"), at + "/value", found));
    }

    /**
     * Finds the locations in one default value, its members and its items.
     *
     * @param value the value
     * @param path  its path
     * @param found receives the references
     */
    private static void defaultValue(@NotNull final JsonNode value,
                                     @NotNull final String path,
                                     @NotNull final List<FoundReference> found) {
        if (value.path("kind").asString("").equals(Property.STRING)) {
            Property.string("", value.path("text").asString("")).location().ifPresent(location -> {
                found.add(new FoundReference(DEFAULT_LOCATION_KIND.id(), location.target(), null, path + "/text"));
            });
        }
        members(value.path("members"), path + "/members", found);
        each(value.path("items"), path + "/items", (item, at) -> defaultValue(item, at, found));
    }

    /**
     * Tells whether a schema has a field that can hold a reference, at any depth.
     *
     * @param schema the schema
     * @return {@code true} if it has one
     */
    private static boolean refers(@NotNull final PropertySchema schema) {
        return schema.fields().stream().anyMatch(MapReferences::refers);
    }

    /**
     * Tells whether a field can hold a reference, itself or inside.
     *
     * @param field the field
     * @return {@code true} if it can
     */
    private static boolean refers(@NotNull final SchemaField field) {
        return field.type() == ValueType.REFERENCE || field.type() == ValueType.MAP
                || field.members().filter(MapReferences::refers).isPresent()
                || field.item().filter(MapReferences::refers).isPresent();
    }

    /**
     * Visits the elements of a stored list with their paths.
     *
     * @param list  the list; nothing is visited if it is none
     * @param path  the list's path
     * @param visit receives each element and its path
     */
    private static void each(@NotNull final JsonNode list,
                             @NotNull final String path,
                             @NotNull final BiConsumer<JsonNode, String> visit) {
        for (int index = 0; list.isArray() && index < list.size(); index++) {
            visit.accept(list.get(index), path + "/" + index);
        }
    }

    /**
     * Escapes a name for a JSON Pointer.
     *
     * @param name the name
     * @return the name as a segment of a path
     */
    @NotNull
    private static String escape(@NotNull final String name) {
        return name.replace("~", "~0").replace("/", "~1");
    }
}
