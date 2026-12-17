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

import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.tiled.Io;
import de.splatgames.parison.map.tiled.ObjectRefs;
import de.splatgames.parison.map.tiled.TiledException;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Reads and writes Tiled's {@code <properties>}: properties of every type, in their order, with class members, list
 * items and multi-line values.
 *
 * <p>Tiled writes {@code <property name type propertytype value>}, leaving out the type {@code string}; a value with a
 * line break as the element's text instead of {@code value}; a class's members in a nested {@code <properties>}; a
 * list's items as {@code <item>} elements. A {@code file} property's path is resolved to the file or document it
 * names, by its extension: a map, tileset, template, world or project file names a document, anything else a file.
 * An {@code object} property is written with its target's current Tiled id when the context knows the target
 * ({@link ObjectRefs}).
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PropertiesXml {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private PropertiesXml() {
    }

    /**
     * Reads a {@code <properties>} element. Anything else it holds, an element other than {@code <property>}, a
     * comment or a processing instruction, is refused: the properties have no form that could keep it.
     *
     * @param properties the element
     * @param io         the context
     * @return the properties, in order
     * @throws TiledException if the element holds anything but properties
     */
    @NotNull
    static List<Property> read(@NotNull final XmlIn.Element properties, @NotNull final Io io) {
        final List<Property> read = new ArrayList<>();
        while (properties.next()) {
            if ("property".equals(properties.childName())) {
                read.add(readOne(properties.child(), io, false));
            } else {
                properties.keep();
            }
        }
        properties.refuseKept();
        return read;
    }

    /**
     * Writes a {@code <properties>} element, unless there are no properties.
     *
     * @param out        the writer
     * @param properties the properties
     * @param io         the context
     */
    static void write(@NotNull final XmlOut out, @NotNull final List<Property> properties, @NotNull final Io io) {
        if (properties.isEmpty()) {
            return;
        }
        out.properties(() -> {
            out.start("properties", List.of(), Optional.empty());
            for (final Property property : properties) {
                writeOne(out, property, io, false);
            }
            out.end();
        });
    }

    /**
     * Reads one {@code <property>} or {@code <item>}.
     *
     * @param element the element
     * @param io      the context
     * @param item    whether it is the item of a list, which has no name
     * @return the property
     */
    @NotNull
    private static Property readOne(@NotNull final XmlIn.Element element, @NotNull final Io io, final boolean item) {
        final String name = element.string("name", "");
        final String type = element.string("type", Property.STRING);
        final Optional<String> propertyType = element.optional("propertytype");
        final String attribute = element.raw("value");
        final List<Property> members = new ArrayList<>();
        final List<Property> items = new ArrayList<>();
        boolean children = false;
        while (element.next()) {
            switch (element.childName()) {
                case "properties" -> {
                    members.addAll(read(element.child(), io));
                    children = true;
                }
                case "item" -> {
                    items.add(readOne(element.child(), io, true));
                    children = true;
                }
                default -> element.keep();
            }
        }
        final boolean asText = attribute == null && !children;
        final String value = attribute != null ? attribute : asText ? element.text() : "";
        final boolean names = "file".equals(type);
        final Optional<DocumentRef> document = names && isDocument(value) ? io.document(value) : Optional.empty();
        final Optional<AssetRef> file = names && !isDocument(value) ? io.asset(value) : Optional.empty();
        final Property plain = new Property(name, type, propertyType, value, members, items, file, document,
                Optional.empty(), Optional.empty());
        final List<Attr> attrs = attributes(plain, value, item);
        final boolean emptied = children && members.isEmpty() && items.isEmpty();
        final Optional<SourceForm> form = asText ? element.textForm(attrs)
                : emptied ? element.bareForm(attrs) : element.form(attrs);
        return form.isEmpty() ? plain : new Property(name, type, propertyType, value, members, items, file, document,
                Optional.empty(), form);
    }

    /**
     * Writes one {@code <property>} or {@code <item>}.
     *
     * @param out      the writer
     * @param property the property
     * @param io       the context
     * @param item     whether it is the item of a list
     */
    private static void writeOne(@NotNull final XmlOut out,
                                 @NotNull final Property property,
                                 @NotNull final Io io,
                                 final boolean item) {
        final String value = "file".equals(property.type())
                ? property.document().isPresent() ? io.documentPath(property.document(), property.value())
                : io.assetPath(property.file(), property.value())
                : ObjectRefs.written(property, io.tmxIds());
        final String element = item ? "item" : "property";
        final List<Attr> attrs = attributes(property, value, item);
        out.start(element, attrs, property.form());
        if (!property.members().isEmpty()) {
            out.start("properties", List.of(), Optional.empty());
            for (final Property member : property.members()) {
                writeOne(out, member, io, false);
            }
            out.end();
        }
        for (final Property each : property.items()) {
            writeOne(out, each, io, true);
        }
        if (isText(property, value)) {
            out.text(value);
        }
        out.end();
    }

    /**
     * Lists the attributes Tiled writes for a property.
     *
     * @param property the property
     * @param value    the value as written
     * @param item     whether it is the item of a list
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> attributes(@NotNull final Property property,
                                         @NotNull final String value,
                                         final boolean item) {
        final boolean compound = "class".equals(property.type()) || "list".equals(property.type())
                || !property.members().isEmpty() || !property.items().isEmpty();
        return new Attr.Builder()
                .unless("name", property.name(), item && property.name().isEmpty())
                .unless("type", property.type(), Property.STRING.equals(property.type()))
                .optional("propertytype", property.propertyType())
                .unless("value", value, compound || isText(property, value))
                .build();
    }

    /**
     * Tells whether a {@code file} property names a document rather than a file: a Tiled map, tileset, template, world
     * or project file, which the import brings in as documents. Asking the other kind would list the path as one that
     * names nothing.
     *
     * @param path the path
     * @return {@code true} for the extensions of Tiled's documents
     */
    private static boolean isDocument(@NotNull final String path) {
        final String lower = path.toLowerCase(Locale.ROOT);
        return lower.endsWith(".tmx") || lower.endsWith(".tsx") || lower.endsWith(".tx") || lower.endsWith(".world")
                || lower.endsWith(".tiled-project");
    }

    /**
     * Tells whether a property's value is written as the element's text.
     *
     * @param property the property
     * @param value    the value as written
     * @return {@code true} for a scalar value with a line break
     */
    private static boolean isText(@NotNull final Property property, @NotNull final String value) {
        return property.members().isEmpty() && property.items().isEmpty() && value.indexOf('\n') >= 0;
    }
}
