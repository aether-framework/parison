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

package de.splatgames.parison.map.agent;

import de.splatgames.parison.map.api.agent.MapReading.ObjectView;
import de.splatgames.parison.map.api.agent.MapReading.PropertyView;
import de.splatgames.parison.map.api.agent.ObjectWriting.PropertyValue;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Shows map objects to agents and turns what agents send back into stored objects: the view of an object, the
 * fingerprint that tells whether it changed since an agent read it, the stored JSON of an object, and custom
 * properties set from text.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ObjectViews {

    /**
     * The property types an agent may set, each with the form of its value.
     */
    @NotNull
    private static final List<Typed> SETTABLE = List.of(
            new Typed(Property.STRING, Pattern.compile("(?s).*")),
            new Typed("int", Pattern.compile("-?[0-9]{1,18}")),
            new Typed("float", Pattern.compile("-?[0-9]{1,18}(\\.[0-9]{1,18})?([eE][-+]?[0-9]{1,3})?")),
            new Typed("bool", Pattern.compile("true|false")),
            new Typed("color", Pattern.compile("(#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?)?")));

    /**
     * The hex digits of a fingerprint.
     */
    private static final int FINGERPRINT_DIGITS = 16;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ObjectViews() {
    }

    /**
     * Returns the view of an object.
     *
     * @param layer  the object layer's id
     * @param id     the object's stable id
     * @param object the object
     * @param cell   the cell its position lies in
     * @return the view
     */
    @NotNull
    public static ObjectView view(@NotNull final String layer,
                                  @NotNull final String id,
                                  @NotNull final MapObject object,
                                  @NotNull final CellPoint cell) {
        return new ObjectView(layer, id, fingerprint(object), object.tmxId(), object.name(), object.type(),
                object.shape(), object.x(), object.y(), object.width(), object.height(), object.rotation(),
                object.gid(), object.visible(), cell.x(), cell.y(), properties(object.properties()));
    }

    /**
     * Returns custom properties as agents see them: a class or enum property's type names its custom type after a
     * colon, such as {@code class:Door}.
     *
     * @param properties the properties
     * @return their views, in order
     */
    @NotNull
    @Unmodifiable
    public static List<PropertyView> properties(@NotNull final List<Property> properties) {
        final List<PropertyView> views = new ArrayList<>();
        for (final Property property : properties) {
            views.add(new PropertyView(property.name(), property.propertyType().map(type -> property.type() + ":"
                    + type).orElse(property.type()), property.value()));
        }
        return List.copyOf(views);
    }

    /**
     * Returns the fingerprint of an object: 16 hex digits of the SHA-256 of its stored JSON, which change whenever
     * anything of the object changes.
     *
     * @param object the object
     * @return the fingerprint
     */
    @NotNull
    public static String fingerprint(@NotNull final MapObject object) {
        try {
            final byte[] digest = MessageDigest.getInstance("SHA-256").digest(json(object).toString()
                    .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, FINGERPRINT_DIGITS);
        } catch (final NoSuchAlgorithmException missing) {
            throw new IllegalStateException("Every Java runtime has SHA-256", missing);
        }
    }

    /**
     * Returns an object as the map stores it.
     *
     * @param object the object
     * @return its JSON
     * @throws IllegalStateException if the codec cannot encode it, which a valid object never causes
     */
    @NotNull
    public static ObjectNode json(@NotNull final MapObject object) {
        final JsonNode encoded = MapObject.CODEC.encodeStart(JsonNodeOps.INSTANCE, Objects.requireNonNull(object,
                "object")).getOrThrow(IllegalStateException::new);
        if (!(encoded instanceof final ObjectNode node)) {
            throw new IllegalStateException("An object encodes to a JSON object");
        }
        return node;
    }

    /**
     * Sets custom properties from text: a property the list has keeps its type and takes the new value, a new one is
     * added at the end with the type asked for.
     *
     * @param properties the properties as they are
     * @param values     the values to set
     * @return the properties after setting the values
     * @throws ToolFailure if a value does not fit its type, a type cannot be set by an agent, or a name is set twice
     */
    @NotNull
    @Unmodifiable
    public static List<Property> set(@NotNull final List<Property> properties,
                                     @NotNull final List<PropertyValue> values) throws ToolFailure {
        final List<Property> result = new ArrayList<>(properties);
        final List<String> named = new ArrayList<>();
        for (final PropertyValue value : values) {
            if (value.name().isBlank()) {
                throw new ToolFailure("A property has a name; one of the properties to set has none");
            }
            if (named.contains(value.name())) {
                throw new ToolFailure("The property " + value.name() + " is set twice in one object");
            }
            named.add(value.name());
            final int at = indexOf(result, value.name());
            if (at < 0) {
                final String type = value.type().orElse(Property.STRING).toLowerCase(Locale.ROOT);
                check(value.name(), type, value.value());
                result.add(new Property(value.name(), type, Optional.empty(), value.value(), List.of(), List.of(),
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
                continue;
            }
            final Property old = result.get(at);
            check(old.name(), old.type(), value.value());
            result.set(at, new Property(old.name(), old.type(), old.propertyType(), value.value(), List.of(),
                    List.of(), Optional.empty(), Optional.empty(), Optional.empty(), old.form()));
        }
        return List.copyOf(result);
    }

    /**
     * Returns the index of a property by name.
     *
     * @param properties the properties
     * @param name       the name
     * @return the index, or -1
     */
    private static int indexOf(@NotNull final List<Property> properties, @NotNull final String name) {
        for (int index = 0; index < properties.size(); index++) {
            if (properties.get(index).name().equals(name)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Checks that a value fits a property type an agent may set.
     *
     * @param name  the property's name
     * @param type  the type
     * @param value the value
     * @throws ToolFailure if the type cannot be set by an agent or the value does not fit it
     */
    private static void check(@NotNull final String name, @NotNull final String type, @NotNull final String value)
            throws ToolFailure {
        for (final Typed typed : SETTABLE) {
            if (typed.type().equals(type)) {
                if (!typed.form().matcher(value).matches()) {
                    throw new ToolFailure("The property " + name + " is of type " + type + "; \"" + value
                            + "\" is no " + type + " value");
                }
                return;
            }
        }
        throw new ToolFailure("The property " + name + " is of type " + type + "; agents set only string, int, "
                + "float, bool and color properties");
    }

    /**
     * A property type an agent may set and the form of its values.
     *
     * @param type the type
     * @param form the form of a value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Typed(@NotNull String type, @NotNull Pattern form) {
    }
}
