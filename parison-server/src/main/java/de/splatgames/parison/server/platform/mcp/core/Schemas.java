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

package de.splatgames.parison.server.platform.mcp.core;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes the JSON Schemas of the core tools' arguments: an object of described properties, each with its type and
 * bounds, so a client checks the arguments before they reach a tool.
 *
 * <p>Instances are builders: not thread-safe, used once per tool while it is created.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Schemas {

    /**
     * The schema being built.
     */
    @NotNull
    private final ObjectNode schema = JsonNodeFactory.instance.objectNode();

    /**
     * Its properties.
     */
    @NotNull
    private final ObjectNode properties;

    /**
     * The names of its required properties.
     */
    @NotNull
    private final ArrayNode required;

    /**
     * Starts an object schema that refuses properties it does not name.
     */
    private Schemas() {
        this.schema.put("type", "object");
        this.properties = this.schema.putObject("properties");
        this.required = this.schema.putArray("required");
        this.schema.put("additionalProperties", false);
    }

    /**
     * Starts an object schema.
     *
     * @return the builder
     */
    @NotNull
    public static Schemas object() {
        return new Schemas();
    }

    /**
     * Adds the required argument {@code project}, the id or the exact name of a project.
     *
     * @return this builder
     */
    @NotNull
    public Schemas project() {
        return this.string("project", "The project to work in: its id, or its exact name, as projects_read lists it.",
                true, 200);
    }

    /**
     * Adds a text property.
     *
     * @param name        its name
     * @param description what it is
     * @param required    whether the tool needs it
     * @param maxLength   its most characters
     * @return this builder
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    public Schemas string(@NotNull final String name,
                          @NotNull final String description,
                          final boolean required,
                          final int maxLength) {
        final ObjectNode property = this.property(name, description, required);
        property.put("type", "string");
        property.put("maxLength", maxLength);
        return this;
    }

    /**
     * Adds a text property limited to some values.
     *
     * @param name        its name
     * @param description what it is
     * @param required    whether the tool needs it
     * @param values      the values it may take
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Schemas choice(@NotNull final String name,
                          @NotNull final String description,
                          final boolean required,
                          @NotNull final List<String> values) {
        final ObjectNode property = this.property(name, description, required);
        property.put("type", "string");
        final ArrayNode allowed = property.putArray("enum");
        values.forEach(allowed::add);
        return this;
    }

    /**
     * Adds a whole-number property.
     *
     * @param name        its name
     * @param description what it is
     * @param required    whether the tool needs it
     * @param minimum     its least value
     * @param maximum     its greatest value
     * @return this builder
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    public Schemas integer(@NotNull final String name,
                           @NotNull final String description,
                           final boolean required,
                           final long minimum,
                           final long maximum) {
        final ObjectNode property = this.property(name, description, required);
        property.put("type", "integer");
        property.put("minimum", minimum);
        property.put("maximum", maximum);
        return this;
    }

    /**
     * Adds a yes-or-no property.
     *
     * @param name        its name
     * @param description what it is
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Schemas flag(@NotNull final String name, @NotNull final String description) {
        this.property(name, description, false).put("type", "boolean");
        return this;
    }

    /**
     * Adds a list of texts.
     *
     * @param name        its name
     * @param description what it is
     * @param required    whether the tool needs it
     * @param maxItems    its most entries
     * @param maxLength   the most characters of an entry
     * @return this builder
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    public Schemas strings(@NotNull final String name,
                           @NotNull final String description,
                           final boolean required,
                           final int maxItems,
                           final int maxLength) {
        final ObjectNode property = this.property(name, description, required);
        property.put("type", "array");
        property.put("minItems", 1);
        property.put("maxItems", maxItems);
        final ObjectNode items = property.putObject("items");
        items.put("type", "string");
        items.put("maxLength", maxLength);
        return this;
    }

    /**
     * Adds a list of objects of a schema.
     *
     * @param name        its name
     * @param description what it is
     * @param required    whether the tool needs it
     * @param maxItems    its most entries
     * @param items       the schema of an entry
     * @return this builder
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    public Schemas objects(@NotNull final String name,
                           @NotNull final String description,
                           final boolean required,
                           final int maxItems,
                           @NotNull final Schemas items) {
        final ObjectNode property = this.property(name, description, required);
        property.put("type", "array");
        property.put("minItems", 1);
        property.put("maxItems", maxItems);
        property.set("items", items.build());
        return this;
    }

    /**
     * Adds an object property of a schema.
     *
     * @param name        its name
     * @param description what it is
     * @param required    whether the tool needs it
     * @param value       the schema of the object
     * @return this builder
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    public Schemas nested(@NotNull final String name,
                          @NotNull final String description,
                          final boolean required,
                          @NotNull final Schemas value) {
        final ObjectNode property = this.property(name, description, required);
        property.setAll(value.build());
        property.put("description", description);
        return this;
    }

    /**
     * Adds a property that holds any JSON value.
     *
     * @param name        its name
     * @param description what it is
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Schemas any(@NotNull final String name, @NotNull final String description) {
        this.property(name, description, false);
        return this;
    }

    /**
     * Returns the schema.
     *
     * @return a copy of the schema
     */
    @NotNull
    public ObjectNode build() {
        final ObjectNode built = this.schema.deepCopy();
        if (this.required.isEmpty()) {
            built.remove("required");
        }
        return built;
    }

    /**
     * Adds a property.
     *
     * @param name        its name
     * @param description what it is
     * @param required    whether the tool needs it
     * @return the property, to be completed
     */
    @NotNull
    private ObjectNode property(@NotNull final String name,
                                @Nullable final String description,
                                final boolean required) {
        Objects.requireNonNull(name, "name");
        final ObjectNode property = this.properties.putObject(name);
        property.put("description", Objects.requireNonNull(description, "description"));
        if (required) {
            this.required.add(name);
        }
        return property;
    }
}
