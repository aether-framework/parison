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

import de.splatgames.parison.map.api.form.KeptText;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.object.Point;
import de.splatgames.parison.map.api.object.TextStyle;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.tiled.Io;
import de.splatgames.parison.map.tiled.Target;
import de.splatgames.parison.map.tiled.TiledException;
import de.splatgames.parison.map.tiled.TiledNumbers;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Reads and writes Tiled's {@code <object>}: its attributes, its properties and its shape element.
 *
 * <p>The shape is a child: none for a rectangle or a tile object, {@code <ellipse/>}, {@code <point/>},
 * {@code <capsule/>}, {@code <polygon points>}, {@code <polyline points>} or {@code <text>}. Points are written as
 * Tiled does, {@code x,y} pairs separated by spaces; a file that wrote them otherwise keeps its text in the object's
 * form under the name {@code points}.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ObjectsXml {

    /**
     * The name under which an object's form keeps the text of its points.
     */
    @NotNull
    private static final String POINTS = "points";

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ObjectsXml() {
    }

    /**
     * Reads an {@code <object>}.
     *
     * @param element the element
     * @param io      the context
     * @param order   the object's place in its layer
     * @return the object
     */
    @NotNull
    static MapObject read(@NotNull final XmlIn.Element element, @NotNull final Io io, @NotNull final String order) {
        final int id = element.integer("id", 0);
        final Optional<String> template = element.optional("template");
        final String name = element.string("name", "");
        final String type = element.string(Target.classAttribute(io.version()), "");
        final long gid = element.unsigned("gid", 0L);
        final double x = element.number("x", 0.0);
        final double y = element.number("y", 0.0);
        final double width = element.number("width", 0.0);
        final double height = element.number("height", 0.0);
        final double rotation = element.number("rotation", 0.0);
        final boolean visible = element.flag("visible", true);
        final double opacity = element.number("opacity", 1.0);
        List<Property> properties = List.of();
        ObjectShape shape = ObjectShape.RECTANGLE;
        List<Point> points = List.of();
        String pointsText = null;
        Optional<TextStyle> text = Optional.empty();
        while (element.next()) {
            final String child = element.childName();
            switch (child) {
                case "properties" -> properties = PropertiesXml.read(element.child(), io);
                case "ellipse", "point", "capsule" -> {
                    shape = ObjectShape.ofFileName(child).orElseThrow();
                    element.child().close();
                }
                case "polygon", "polyline" -> {
                    shape = ObjectShape.ofFileName(child).orElseThrow();
                    final XmlIn.Element line = element.child();
                    pointsText = line.string(POINTS, "");
                    points = parsePoints(pointsText, line);
                    line.close();
                }
                case "text" -> {
                    shape = ObjectShape.TEXT;
                    text = Optional.of(readText(element.child()));
                }
                default -> element.keep();
            }
        }
        final MapObject plain = new MapObject(x, y, id, order, name, type, shape, width, height, rotation, gid, visible,
                opacity, template, points, text, properties, Optional.empty());
        Optional<SourceForm> form = element.form(attributes(plain, io));
        if (pointsText != null && !pointsText.equals(pointsText(points))) {
            form = Optional.of(withText(form, new KeptText(POINTS, pointsText, pointsText(points))));
        }
        return form.isEmpty() ? plain : new MapObject(x, y, id, order, name, type, shape, width, height, rotation, gid,
                visible, opacity, template, points, text, properties, form);
    }

    /**
     * Writes an {@code <object>}.
     *
     * @param out    the writer
     * @param object the object
     * @param io     the context
     */
    static void write(@NotNull final XmlOut out, @NotNull final MapObject object, @NotNull final Io io) {
        out.start("object", attributes(object, io), object.form());
        PropertiesXml.write(out, object.properties(), io);
        switch (object.shape()) {
            case ELLIPSE, POINT, CAPSULE -> out.empty(object.shape().fileName(), List.of(), Optional.empty());
            case POLYGON, POLYLINE -> {
                final String canonical = pointsText(object.points());
                final String text = object.form().flatMap(form -> form.text(POINTS))
                        .map(kept -> kept.textFor(canonical)).orElse(canonical);
                out.empty(object.shape().fileName(), List.of(new Attr(POINTS, text, false)), Optional.empty());
            }
            case TEXT -> {
                final TextStyle text = object.text().orElse(null);
                if (text != null) {
                    out.start("text", textAttributes(text), text.form()).text(text.text()).end();
                }
            }
            default -> {
                // A rectangle and a tile object have no shape element.
            }
        }
        out.end();
    }

    /**
     * Lists the attributes Tiled writes for an object.
     *
     * @param object the object
     * @param io     the context
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> attributes(@NotNull final MapObject object, @NotNull final Io io) {
        return new Attr.Builder()
                .integer("id", object.tmxId(), 0)
                .optional("template", object.template())
                .text("name", object.name())
                .text(Target.classAttribute(io.version()), object.type())
                .unless("gid", Long.toString(object.gid()), object.gid() == 0L)
                .always("x", TiledNumbers.format(object.x()))
                .always("y", TiledNumbers.format(object.y()))
                .number("width", object.width(), 0.0)
                .number("height", object.height(), 0.0)
                .number("rotation", object.rotation(), 0.0)
                .number("opacity", object.opacity(), 1.0)
                .flag("visible", object.visible(), true)
                .build();
    }

    /**
     * Reads a {@code <text>} element.
     *
     * @param element the element
     * @return the text and its style
     */
    @NotNull
    private static TextStyle readText(@NotNull final XmlIn.Element element) {
        final Optional<String> fontFamily = element.optional("fontfamily");
        final int size = element.integer("pixelsize", -1);
        final boolean wrap = element.flag("wrap", false);
        final Optional<String> color = element.optional("color");
        final boolean bold = element.flag("bold", false);
        final boolean italic = element.flag("italic", false);
        final boolean underline = element.flag("underline", false);
        final boolean strikeout = element.flag("strikeout", false);
        final boolean kerning = element.flag("kerning", true);
        final Optional<String> hAlign = element.optional("halign");
        final Optional<String> vAlign = element.optional("valign");
        final String content = element.text();
        final Optional<Integer> pixelSize = size < 0 ? Optional.empty() : Optional.of(size);
        final TextStyle plain = new TextStyle(content, fontFamily, pixelSize, wrap, color, bold, italic, underline,
                strikeout, kerning, hAlign, vAlign, Optional.empty());
        final Optional<SourceForm> form = element.textForm(textAttributes(plain));
        return form.isEmpty() ? plain : new TextStyle(content, fontFamily, pixelSize, wrap, color, bold, italic,
                underline, strikeout, kerning, hAlign, vAlign, form);
    }

    /**
     * Lists the attributes Tiled writes for a text.
     *
     * @param text the text
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> textAttributes(@NotNull final TextStyle text) {
        return new Attr.Builder()
                .optional("fontfamily", text.fontFamily())
                .optional("pixelsize", text.pixelSize().map(String::valueOf))
                .flag("wrap", text.wrap(), false)
                .optional("color", text.color())
                .flag("bold", text.bold(), false)
                .flag("italic", text.italic(), false)
                .flag("underline", text.underline(), false)
                .flag("strikeout", text.strikeout(), false)
                .flag("kerning", text.kerning(), true)
                .optional("halign", text.hAlign())
                .optional("valign", text.vAlign())
                .build();
    }

    /**
     * Reads the points of a polygon or polyline.
     *
     * @param text    the attribute's text
     * @param element the element, for messages
     * @return the points
     * @throws TiledException if a point is not two numbers
     */
    @NotNull
    private static List<Point> parsePoints(@NotNull final String text, @NotNull final XmlIn.Element element) {
        final List<Point> points = new ArrayList<>();
        for (final String pair : text.strip().split("\\s+", -1)) {
            if (pair.isEmpty()) {
                continue;
            }
            final int comma = pair.indexOf(',');
            if (comma < 0) {
                throw element.problem(POINTS, "\"" + pair + "\" is not a point x,y");
            }
            try {
                points.add(new Point(TiledNumbers.parseDouble(pair.substring(0, comma)),
                        TiledNumbers.parseDouble(pair.substring(comma + 1))));
            } catch (final NumberFormatException exception) {
                throw element.problem(POINTS, "\"" + pair + "\" is not a point x,y");
            }
        }
        return points;
    }

    /**
     * Writes points as Tiled does.
     *
     * @param points the points
     * @return the text, such as {@code 0,0 16,0 16,16}
     */
    @NotNull
    private static String pointsText(@NotNull final List<Point> points) {
        final StringBuilder text = new StringBuilder();
        for (final Point point : points) {
            if (!text.isEmpty()) {
                text.append(' ');
            }
            text.append(TiledNumbers.format(point.x())).append(',').append(TiledNumbers.format(point.y()));
        }
        return text.toString();
    }

    /**
     * Adds a kept text to a form.
     *
     * @param form the form, possibly empty
     * @param text the kept text
     * @return the form with the text
     */
    @NotNull
    private static SourceForm withText(@NotNull final Optional<SourceForm> form, @NotNull final KeptText text) {
        if (form.isEmpty()) {
            return new SourceForm(List.of(), List.of(text), List.of(), List.of(), List.of(), Optional.empty());
        }
        final List<KeptText> texts = new ArrayList<>(form.get().texts());
        texts.add(text);
        return new SourceForm(form.get().order(), texts, form.get().attributes(), form.get().elements(),
                form.get().spaces(), form.get().propertiesAt());
    }
}
