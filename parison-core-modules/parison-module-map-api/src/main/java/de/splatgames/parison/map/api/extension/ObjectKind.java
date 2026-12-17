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
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A typed kind of map object another module contributes to {@link MapApi#OBJECT_KINDS}: an NPC spot, a door, a light, a
 * spawn point.
 *
 * <p>A kind names what Tiled sees ({@link #tmxType()}, the object's class), what people see (a name and an icon), the
 * shapes it may have, its properties as a {@link PropertySchema}, and optionally data beyond Tiled's properties as a
 * payload of the contributor's {@link PayloadType}, and a check. A kind that is a {@link #location()} appears in other
 * modules' location pickers and in {@link Maps#locations}. Its id is the contributing module's id, a colon and its
 * {@link #name()}, such as {@code acme.npc:npc-spot}.
 *
 * <h2>Usage</h2>
 * An object kind with three properties:
 * {@snippet lang=java id=objectKind :
 * spec.contribute(MapApi.OBJECT_KINDS, ObjectKind.builder("npc-spot")
 *         .displayName(LocalizedText.of("NPC spot", Map.of("de", "NPC-Platz", "ja", "NPC の位置")))
 *         .icon("user-round")
 *         .shapes(ObjectShape.POINT)
 *         .location()
 *         .schema(PropertySchema.builder()
 *                 .text("character").required()
 *                 .enumeration("face", "down", "up", "left", "right").defaultValue("down")
 *                 .integer("wait").unit(Unit.SECONDS).range(0, 600)
 *                 .build())
 *         .build());
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>An object is of the kind when its {@link MapObject#type()} equals {@link #tmxType()}. Two kinds with one
 *       Tiled type: the first by contributor id counts.</li>
 *   <li>Live edits are never refused by a kind: Tiled allows any property. The inspector keeps values typed, and
 *       {@link Maps#problems(String)} reports the schema's problems and the check's.</li>
 *   <li>The object's payload of {@link #payload()} is migrated by the contributor's fixes and kept untouched while the
 *       contributor is absent; TMX files never carry it.</li>
 *   <li>The browser reads the kind's description ({@link #describe()}); the check runs on the server only.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe as far as their check is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapApi#OBJECT_KINDS
 */
public final class ObjectKind {

    /**
     * The kind's name.
     */
    @NotNull
    private final String name;

    /**
     * The name people see.
     */
    @NotNull
    private final LocalizedText displayName;

    /**
     * The Lucide icon's name.
     */
    @NotNull
    private final String icon;

    /**
     * The shapes allowed, in the order of {@link ObjectShape}.
     */
    @NotNull
    @Unmodifiable
    private final List<ObjectShape> shapes;

    /**
     * The shape a new object gets.
     */
    @NotNull
    private final ObjectShape defaultShape;

    /**
     * The class Tiled sees.
     */
    @NotNull
    private final String tmxType;

    /**
     * Whether objects of the kind are locations.
     */
    private final boolean location;

    /**
     * The properties.
     */
    @NotNull
    private final PropertySchema schema;

    /**
     * The payload type, if any.
     */
    @Nullable
    private final PayloadType payload;

    /**
     * The check, if any.
     */
    @Nullable
    private final ObjectCheck check;

    /**
     * Creates a kind from a checked builder.
     *
     * @param builder the builder
     */
    private ObjectKind(@NotNull final Builder builder) {
        this.name = builder.name;
        this.displayName = builder.displayName == null ? LocalizedText.of(builder.name) : builder.displayName;
        this.icon = builder.icon;
        this.shapes = List.copyOf(builder.shapes);
        this.defaultShape = Objects.requireNonNull(builder.defaultShape);
        this.tmxType = builder.tmxType == null ? builder.name : builder.tmxType;
        this.location = builder.location;
        this.schema = builder.schema;
        this.payload = builder.payload;
        this.check = builder.check;
    }

    /**
     * Starts a kind.
     *
     * @param name the kind's name, 1 to 48 lower-case letters, digits and single inner hyphens, starting with a
     *             letter; unique among the contributor's kinds
     * @return the builder
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name breaks the rule
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder builder(@NotNull final String name) {
        return new Builder(Describe.name("object kind", Objects.requireNonNull(name, "name")));
    }

    /**
     * Returns the id of a contributed kind: the contributor's id, a colon and the kind's name.
     *
     * @param contribution the contribution
     * @return the id, such as {@code acme.npc:npc-spot}
     * @throws NullPointerException if {@code contribution} is {@code null}
     */
    @NotNull
    public static String idOf(@NotNull final Contributed<ObjectKind> contribution) {
        return Objects.requireNonNull(contribution, "contribution").contributor().value() + ":"
                + contribution.extension().name();
    }

    /**
     * Returns the kind's name.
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
     * @return the display name; the kind's name unless one was given
     */
    @NotNull
    public LocalizedText displayName() {
        return this.displayName;
    }

    /**
     * Returns the icon the editor shows for the kind's objects.
     *
     * @return a Lucide icon's name; {@code map-pin} unless one was given
     */
    @NotNull
    public String icon() {
        return this.icon;
    }

    /**
     * Returns the shapes an object of the kind may have.
     *
     * @return the shapes, in the order of {@link ObjectShape}; every shape unless some were given
     */
    @NotNull
    @Unmodifiable
    public List<ObjectShape> shapes() {
        return this.shapes;
    }

    /**
     * Returns the shape a new object of the kind gets.
     *
     * @return the shape; {@link ObjectShape#POINT} when allowed, the first allowed shape otherwise, unless one was
     * given
     */
    @NotNull
    public ObjectShape defaultShape() {
        return this.defaultShape;
    }

    /**
     * Returns the class Tiled sees: an object is of the kind when its type equals it.
     *
     * @return the Tiled type; the kind's name unless one was given
     */
    @NotNull
    public String tmxType() {
        return this.tmxType;
    }

    /**
     * Tells whether objects of the kind are locations other modules may point at.
     *
     * @return {@code true} for a location kind
     */
    public boolean location() {
        return this.location;
    }

    /**
     * Returns the kind's properties.
     *
     * @return the schema; {@link PropertySchema#EMPTY} unless one was given
     */
    @NotNull
    public PropertySchema schema() {
        return this.schema;
    }

    /**
     * Returns the type of the data an object of the kind keeps beyond Tiled's properties.
     *
     * @return the contributor's payload type, or empty
     */
    @NotNull
    public Optional<PayloadType> payload() {
        return Optional.ofNullable(this.payload);
    }

    /**
     * Returns the check of the kind's objects.
     *
     * @return the check, or empty
     */
    @NotNull
    public Optional<ObjectCheck> check() {
        return Optional.ofNullable(this.check);
    }

    /**
     * Describes the kind for the browser.
     *
     * <p>The description is {@code {"name", "displayName", "icon", "shapes", "defaultShape", "tmxType", "location",
     * "schema"}} and {@code "payload"} when the kind has one: the name, the localized display name, the icon, the
     * shapes and the default shape in lower case, the Tiled type, whether it is a location, the schema's JSON form and
     * the payload type's id. The browser forms the kind's id from the contributor the answer names and the name.
     *
     * @return the description
     */
    @NotNull
    public ObjectNode describe() {
        final ObjectNode node = Describe.NODES.objectNode();
        node.put("name", this.name);
        node.set("displayName", Describe.text(this.displayName));
        node.put("icon", this.icon);
        final ArrayNode shapeNames = node.putArray("shapes");
        this.shapes.forEach(shape -> shapeNames.add(shape.fileName()));
        node.put("defaultShape", this.defaultShape.fileName());
        node.put("tmxType", this.tmxType);
        node.put("location", this.location);
        node.set("schema", Describe.schema(this.schema));
        if (this.payload != null) {
            node.put("payload", this.payload.id());
        }
        return node;
    }

    /**
     * Names the kind.
     *
     * @return for example {@code ObjectKind[npc-spot as npc_spot]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ObjectKind[" + this.name + " as " + this.tmxType + "]";
    }

    /**
     * Collects a kind's attributes.
     *
     * <p>Instances are not thread-safe; use one per kind.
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
         * The icon.
         */
        @NotNull
        private String icon = "map-pin";

        /**
         * The shapes.
         */
        @NotNull
        private Set<ObjectShape> shapes = EnumSet.allOf(ObjectShape.class);

        /**
         * The default shape, if given or derived.
         */
        @Nullable
        private ObjectShape defaultShape;

        /**
         * The Tiled type, if given.
         */
        @Nullable
        private String tmxType;

        /**
         * Whether objects are locations.
         */
        private boolean location;

        /**
         * The schema.
         */
        @NotNull
        private PropertySchema schema = PropertySchema.EMPTY;

        /**
         * The payload type, if given.
         */
        @Nullable
        private PayloadType payload;

        /**
         * The check, if given.
         */
        @Nullable
        private ObjectCheck check;

        /**
         * Starts a kind.
         *
         * @param name the checked name
         */
        private Builder(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Sets the name people see.
         *
         * @param text the name, with its translations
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
         * Sets the icon.
         *
         * @param lucideName a Lucide icon's name, such as {@code user-round}
         * @return this builder
         * @throws NullPointerException if {@code lucideName} is {@code null}
         * @throws IllegalArgumentException if the name is no icon name
         */
        @NotNull
        @Contract("_ -> this")
        public Builder icon(@NotNull final String lucideName) {
            this.icon = Describe.icon(Objects.requireNonNull(lucideName, "lucideName"));
            return this;
        }

        /**
         * Sets the shapes an object of the kind may have.
         *
         * @param allowed the shapes, at least one
         * @return this builder
         * @throws NullPointerException if {@code allowed} or one of them is {@code null}
         * @throws IllegalArgumentException if no shape is given
         */
        @NotNull
        @Contract("_ -> this")
        public Builder shapes(@NotNull final ObjectShape... allowed) {
            if (Objects.requireNonNull(allowed, "allowed").length == 0) {
                throw new IllegalArgumentException("An object kind allows at least one shape");
            }
            final Set<ObjectShape> set = EnumSet.noneOf(ObjectShape.class);
            for (final ObjectShape shape : allowed) {
                set.add(Objects.requireNonNull(shape, "shape"));
            }
            this.shapes = set;
            return this;
        }

        /**
         * Sets the shape a new object gets.
         *
         * @param shape one of the allowed shapes
         * @return this builder
         * @throws NullPointerException if {@code shape} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder defaultShape(@NotNull final ObjectShape shape) {
            this.defaultShape = Objects.requireNonNull(shape, "shape");
            return this;
        }

        /**
         * Sets the class Tiled sees.
         *
         * @param type the Tiled type, such as {@code npc_spot}; not blank, at most 128 characters
         * @return this builder
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if the type is blank or too long
         */
        @NotNull
        @Contract("_ -> this")
        public Builder tmxType(@NotNull final String type) {
            if (Objects.requireNonNull(type, "type").isBlank() || type.length() > 128) {
                throw new IllegalArgumentException("A Tiled type is not blank and has at most 128 characters");
            }
            this.tmxType = type;
            return this;
        }

        /**
         * Makes objects of the kind locations other modules may point at.
         *
         * @return this builder
         */
        @NotNull
        @Contract("-> this")
        public Builder location() {
            this.location = true;
            return this;
        }

        /**
         * Sets the kind's properties.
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
         * Sets the type of the data an object keeps beyond Tiled's properties; the contributor declares it with
         * {@link de.splatgames.parison.module.api.ModuleSpec#payload}.
         *
         * @param type the payload type
         * @return this builder
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder payload(@NotNull final PayloadType type) {
            this.payload = Objects.requireNonNull(type, "type");
            return this;
        }

        /**
         * Sets the check of the kind's objects.
         *
         * @param objectCheck the check
         * @return this builder
         * @throws NullPointerException if {@code objectCheck} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder check(@NotNull final ObjectCheck objectCheck) {
            this.check = Objects.requireNonNull(objectCheck, "objectCheck");
            return this;
        }

        /**
         * Builds the kind.
         *
         * @return the kind
         * @throws IllegalArgumentException if the default shape is not one of the allowed shapes
         */
        @NotNull
        @Contract("-> new")
        public ObjectKind build() {
            if (this.defaultShape == null) {
                this.defaultShape = this.shapes.contains(ObjectShape.POINT) ? ObjectShape.POINT
                        : this.shapes.iterator().next();
            } else if (!this.shapes.contains(this.defaultShape)) {
                throw new IllegalArgumentException("The default shape " + this.defaultShape.name().toLowerCase(
                        Locale.ROOT) + " of object kind " + this.name + " is not one of its shapes "
                        + new ArrayList<>(this.shapes));
            }
            return new ObjectKind(this);
        }
    }
}
