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

package de.splatgames.parison.map.tiled.xml;

import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.EditorSettings;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.map.tiled.Io;
import de.splatgames.parison.map.tiled.ObjectRefs;
import de.splatgames.parison.map.tiled.Target;
import de.splatgames.parison.map.tiled.TiledException;
import de.splatgames.parison.map.tiled.TiledNumbers;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;

/**
 * Reads and writes a whole TMX file: the {@code <map>} element, its editor settings, properties, tilesets and layers.
 *
 * <p>Tiled writes the map's children in the order editor settings, properties, tilesets, layers. An external tileset
 * is a {@code <tileset firstgid source>} whose path is resolved to the tileset document the import creates from that
 * file; an embedded tileset is read whole.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapXml {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private MapXml() {
    }

    /**
     * Reads a TMX file.
     *
     * @param text the file as text
     * @param io   the context; its version is replaced by the file's
     * @return the map
     * @throws TiledException if the file cannot be read
     */
    @NotNull
    public static TileMap read(@NotNull final String text, @NotNull final Io io) {
        final XmlIn in = new XmlIn(text);
        final XmlIn.Element root = in.root("map");
        final Optional<String> version = root.optional("version");
        final Io read = io.withVersion(version.orElse("1.10"));
        final Optional<String> tiledVersion = root.optional("tiledversion");
        final String className = root.string("class", "");
        final String orientation = root.string("orientation", "orthogonal");
        final Optional<String> renderOrder = root.optional("renderorder");
        final int compressionLevel = root.integer("compressionlevel", -1);
        final int width = root.integer("width", 0);
        final int height = root.integer("height", 0);
        final int tileWidth = root.integer("tilewidth", 0);
        final int tileHeight = root.integer("tileheight", 0);
        final boolean infinite = root.flag("infinite", false);
        final int hexSideLength = root.integer("hexsidelength", 0);
        final Optional<String> staggerAxis = root.optional("staggeraxis");
        final Optional<String> staggerIndex = root.optional("staggerindex");
        final double originX = root.number("parallaxoriginx", 0.0);
        final double originY = root.number("parallaxoriginy", 0.0);
        final Optional<String> background = root.optional("backgroundcolor");
        final int nextLayerId = root.integer("nextlayerid", 0);
        final int nextObjectId = root.integer("nextobjectid", 0);
        if (width < 0 || height < 0 || tileWidth < 0 || tileHeight < 0 || nextLayerId < 0 || nextObjectId < 0) {
            throw new TiledException("<map> has a negative size or id counter");
        }
        Optional<EditorSettings> editor = Optional.empty();
        List<Property> properties = List.of();
        final List<TilesetUse> tilesets = new ArrayList<>();
        final List<Layer> layers = new ArrayList<>();
        final LayersXml.Contents contents = new LayersXml.Contents(infinite, compressionLevel);
        while (root.next()) {
            final String child = root.childName();
            if ("editorsettings".equals(child)) {
                editor = Optional.of(readEditorSettings(root.child()));
            } else if ("properties".equals(child)) {
                root.expectProperties(editor.isPresent() ? 1 : 0);
                properties = PropertiesXml.read(root.child(), read);
            } else if ("tileset".equals(child)) {
                tilesets.add(readTileset(root.child(), read));
            } else if (LayersXml.isLayer(child)) {
                layers.add(LayersXml.read(root.child(), read, contents));
            } else {
                root.keep();
            }
        }
        // A property may point at an object of a later layer, so references resolve once every layer is read.
        final Map<Integer, String> index = ObjectRefs.byTmxId(contents.objects);
        properties = ObjectRefs.resolve(properties, index);
        final List<Layer> resolved = ObjectRefs.resolveLayers(layers, index);
        ObjectRefs.resolveObjects(contents.objects, index);
        final MapHead plain = new MapHead(version, tiledVersion, className, orientation, renderOrder,
                compressionLevel, width, height, tileWidth, tileHeight, hexSideLength, staggerAxis, staggerIndex,
                originX, originY, background, infinite, nextLayerId, nextObjectId, properties, editor, tilesets,
                resolved, List.of(), Optional.empty(), FileForm.XML);
        final Optional<SourceForm> form = root.form(attributes(plain, read));
        in.finish();
        final MapHead head = new MapHead(version, tiledVersion, className, orientation, renderOrder,
                compressionLevel, width, height, tileWidth, tileHeight, hexSideLength, staggerAxis, staggerIndex,
                originX, originY, background, infinite, nextLayerId, nextObjectId, properties, editor, tilesets,
                resolved, List.of(), form, in.file());
        return new TileMap(head, contents.tiles, contents.objects, new TreeMap<>());
    }

    /**
     * Writes a TMX file.
     *
     * @param map     the map
     * @param context the context, with the version to write; the map's objects are added for its object properties
     * @return the file's bytes
     */
    @NotNull
    public static byte[] write(@NotNull final TileMap map, @NotNull final Io context) {
        final Io io = context.withTmxIds(ObjectRefs.tmxIds(map.objects()));
        final MapHead head = map.head();
        final XmlOut out = new XmlOut(head.file());
        out.start("map", attributes(head, io), head.form());
        head.editorSettings().ifPresent(settings -> writeEditorSettings(out, settings));
        PropertiesXml.write(out, head.properties(), io);
        for (final TilesetUse use : head.tilesets()) {
            if (use.embedded().isPresent()) {
                TilesetXml.write(out, use.embedded().get(), io, OptionalInt.of(use.firstGid()));
            } else {
                out.empty("tileset", useAttributes(use.firstGid(), io.documentPath(use.tileset(), use.source())),
                        use.form());
            }
        }
        for (final Layer layer : head.layers()) {
            LayersXml.write(out, layer, map, io);
        }
        out.end();
        return out.finish();
    }

    /**
     * Lists the attributes Tiled writes for a map.
     *
     * @param head the map's head
     * @param io   the context, with the version
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> attributes(@NotNull final MapHead head, @NotNull final Io io) {
        final boolean origin = head.parallaxOriginX() != 0.0 || head.parallaxOriginY() != 0.0;
        return new Attr.Builder()
                .always("version", io.version())
                .optional("tiledversion", head.tiledVersion())
                .unless("class", head.className(), !Target.writesClasses(io.version()) || head.className().isEmpty())
                .always("orientation", head.orientation())
                .optional("renderorder", head.renderOrder())
                .integer("compressionlevel", head.compressionLevel(), -1)
                .always("width", Integer.toString(head.width()))
                .always("height", Integer.toString(head.height()))
                .always("tilewidth", Integer.toString(head.tileWidth()))
                .always("tileheight", Integer.toString(head.tileHeight()))
                .always("infinite", head.infinite() ? "1" : "0")
                .integer("hexsidelength", head.hexSideLength(), 0)
                .optional("staggeraxis", head.staggerAxis())
                .optional("staggerindex", head.staggerIndex())
                .unless("parallaxoriginx", TiledNumbers.format(head.parallaxOriginX()), !origin)
                .unless("parallaxoriginy", TiledNumbers.format(head.parallaxOriginY()), !origin)
                .optional("backgroundcolor", head.backgroundColor())
                .always("nextlayerid", Integer.toString(head.nextLayerId()))
                .always("nextobjectid", Integer.toString(head.nextObjectId()))
                .build();
    }

    /**
     * Reads a map's {@code <tileset>}, external or embedded.
     *
     * @param element the element
     * @param io      the context
     * @return the tileset's use
     */
    @NotNull
    private static TilesetUse readTileset(@NotNull final XmlIn.Element element, @NotNull final Io io) {
        final int firstGid = element.integer("firstgid", 1);
        if (firstGid < 1 || firstGid > TilesetUse.MAX_GID) {
            throw element.problem("firstgid", "it lies outside 1 to " + TilesetUse.MAX_GID);
        }
        final String source = element.raw("source");
        if (source != null) {
            final Optional<DocumentRef> tileset = io.document(source);
            final Optional<SourceForm> form = element.form(useAttributes(firstGid, source));
            return new TilesetUse(firstGid, source, tileset, Optional.empty(), 0, form);
        }
        final Tileset embedded = TilesetXml.read(element, io, Optional.empty(), OptionalInt.of(firstGid),
                () -> FileForm.XML);
        return new TilesetUse(firstGid, "", Optional.empty(), Optional.of(embedded), embedded.tileCount(),
                Optional.empty());
    }

    /**
     * Lists the attributes Tiled writes for an external tileset of a map.
     *
     * @param firstGid the first gid
     * @param source   the path to write
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> useAttributes(final int firstGid, @NotNull final String source) {
        return new Attr.Builder().always("firstgid", Integer.toString(firstGid)).always("source", source).build();
    }

    /**
     * Reads {@code <editorsettings>}.
     *
     * @param element the element
     * @return the settings
     */
    @NotNull
    private static EditorSettings readEditorSettings(@NotNull final XmlIn.Element element) {
        int chunkWidth = 0;
        int chunkHeight = 0;
        Optional<String> target = Optional.empty();
        Optional<String> format = Optional.empty();
        Optional<SourceForm> chunkForm = Optional.empty();
        Optional<SourceForm> exportForm = Optional.empty();
        while (element.next()) {
            switch (element.childName()) {
                case "chunksize" -> {
                    final XmlIn.Element chunk = element.child();
                    chunkWidth = chunk.integer("width", 0);
                    chunkHeight = chunk.integer("height", 0);
                    chunkForm = chunk.form(chunkSizeAttributes(chunkWidth, chunkHeight));
                }
                case "export" -> {
                    final XmlIn.Element export = element.child();
                    target = export.optional("target");
                    format = export.optional("format");
                    exportForm = export.form(exportAttributes(target, format));
                }
                default -> element.keep();
            }
        }
        if (chunkWidth < 0 || chunkHeight < 0 || chunkWidth > LayersXml.MAX_CHUNK
                || chunkHeight > LayersXml.MAX_CHUNK) {
            throw new TiledException("<chunksize> is " + chunkWidth + " by " + chunkHeight + "; a chunk has 1 to "
                    + LayersXml.MAX_CHUNK + " cells on each side");
        }
        return new EditorSettings(chunkWidth, chunkHeight, target, format, element.form(List.of()), chunkForm,
                exportForm);
    }

    /**
     * Writes {@code <editorsettings>}.
     *
     * @param out      the writer
     * @param settings the settings
     */
    private static void writeEditorSettings(@NotNull final XmlOut out, @NotNull final EditorSettings settings) {
        out.start("editorsettings", List.of(), settings.form());
        if (settings.chunkWidth() > 0 || settings.chunkHeight() > 0) {
            out.empty("chunksize", chunkSizeAttributes(settings.chunkWidth(), settings.chunkHeight()),
                    settings.chunkSizeForm());
        }
        if (settings.exportTarget().isPresent() || settings.exportFormat().isPresent()) {
            out.empty("export", exportAttributes(settings.exportTarget(), settings.exportFormat()),
                    settings.exportForm());
        }
        out.end();
    }

    /**
     * Lists the attributes Tiled writes for {@code <chunksize>}.
     *
     * @param width  the chunk width
     * @param height the chunk height
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> chunkSizeAttributes(final int width, final int height) {
        return new Attr.Builder().always("width", Integer.toString(width)).always("height", Integer.toString(height))
                .build();
    }

    /**
     * Lists the attributes Tiled writes for {@code <export>}.
     *
     * @param target the target file
     * @param format the format
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> exportAttributes(@NotNull final Optional<String> target,
                                               @NotNull final Optional<String> format) {
        return new Attr.Builder().optional("target", target).optional("format", format).build();
    }
}
