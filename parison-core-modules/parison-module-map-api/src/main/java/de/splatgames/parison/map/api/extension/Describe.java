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

import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Helpers for the descriptions the browser reads of the Map module's described extension points, and for the rules
 * the contributions' names share.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Describe {

    /**
     * The nodes of the descriptions.
     */
    @NotNull
    static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * A contribution's name: a lower-case letter, then up to 47 lower-case letters, digits and single inner hyphens.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[a-z](?:[a-z0-9]|-(?=[a-z0-9])){0,47}");

    /**
     * An icon's name, as Lucide names its icons.
     */
    @NotNull
    private static final Pattern ICON = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    /**
     * Prevents instantiation; the class only holds helpers.
     */
    private Describe() {
    }

    /**
     * Checks a contribution's name.
     *
     * @param what what is named, for the message
     * @param name the name
     * @return the name
     * @throws IllegalArgumentException if the name breaks the rule
     */
    @NotNull
    static String name(@NotNull final String what, @NotNull final String name) {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid " + what + " name \"" + name + "\": use 1 to 48 lower-case "
                    + "letters a-z, digits and single inner hyphens, starting with a letter, for example npc-spot");
        }
        return name;
    }

    /**
     * Checks an icon's name.
     *
     * @param icon the name
     * @return the name
     * @throws IllegalArgumentException if it is not a Lucide icon name of at most 64 characters
     */
    @NotNull
    static String icon(@NotNull final String icon) {
        if (icon.length() > 64 || !ICON.matcher(icon).matches()) {
            throw new IllegalArgumentException("Invalid icon name \"" + icon + "\": use a Lucide icon's name such as "
                    + "map-pin");
        }
        return icon;
    }

    /**
     * Writes a localized text: the text under {@code en}, then its translations by tag.
     *
     * @param text the text
     * @return the JSON form
     */
    @NotNull
    static ObjectNode text(@NotNull final LocalizedText text) {
        final ObjectNode node = NODES.objectNode();
        node.put("en", text.text());
        for (final Map.Entry<String, String> translation : text.translations().entrySet()) {
            if (!translation.getKey().equals("en")) {
                node.put(translation.getKey(), translation.getValue());
            }
        }
        return node;
    }

    /**
     * Writes a schema in the form of {@link PropertySchema#CODEC}.
     *
     * @param schema the schema
     * @return the JSON form
     */
    @NotNull
    static JsonNode schema(@NotNull final PropertySchema schema) {
        return PropertySchema.CODEC.encodeStart(JsonNodeOps.INSTANCE, schema).getOrThrow(IllegalStateException::new);
    }

    /**
     * Writes layer kinds in lower case.
     *
     * @param kinds the kinds
     * @return the JSON array
     */
    @NotNull
    static ArrayNode layerKinds(@NotNull final Collection<LayerKind> kinds) {
        final ArrayNode array = NODES.arrayNode();
        kinds.forEach(kind -> array.add(kind.name().toLowerCase(Locale.ROOT)));
        return array;
    }
}
