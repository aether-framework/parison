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

package de.splatgames.parison.server.platform.mcp.tool;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Finds and shows invisible format characters in what tools return.
 *
 * <p>Text people wrote reaches the model in tool results, and characters of the Unicode category {@code Cf} (zero-width
 * joiners, direction marks, tag characters) are invisible to a person reading the same text. Parison never removes
 * them: an agent's next change names the value it read as its base, and a value with characters taken out would never
 * match; translations hold zero-width joiners on purpose. Instead the structured result keeps every value exactly as
 * stored, and the text rendering shows each such character as a JSON escape {@code \}{@code uXXXX}, which is the same
 * JSON value, so a model that reads the text sees where they are. The result is flagged as well.
 *
 * <p>Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FormatCharacters {

    /**
     * Not instantiable.
     */
    private FormatCharacters() {
    }

    /**
     * Tells whether a JSON value holds a format character in a string or a property name.
     *
     * @param value the value
     * @return {@code true} if one occurs anywhere
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public static boolean in(@NotNull final JsonNode value) {
        Objects.requireNonNull(value, "value");
        if (value.isString()) {
            return in(value.asString());
        }
        if (value.isObject()) {
            for (final Map.Entry<String, JsonNode> property : value.properties()) {
                if (in(property.getKey()) || in(property.getValue())) {
                    return true;
                }
            }
            return false;
        }
        for (final JsonNode child : value) {
            if (in(child)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tells whether a text holds a format character.
     *
     * @param text the text
     * @return {@code true} if one occurs
     * @throws NullPointerException if {@code text} is {@code null}
     */
    public static boolean in(@NotNull final String text) {
        return text.codePoints().anyMatch(point -> Character.getType(point) == Character.FORMAT);
    }

    /**
     * Escapes the format characters of a JSON text, which leaves the JSON value it stands for unchanged.
     *
     * @param json JSON text, as a serializer wrote it
     * @return the text with every format character written as a JSON escape
     * @throws NullPointerException if {@code json} is {@code null}
     */
    @NotNull
    public static String escaped(@NotNull final String json) {
        final StringBuilder out = new StringBuilder(json.length());
        json.codePoints().forEach(point -> {
            if (Character.getType(point) != Character.FORMAT) {
                out.appendCodePoint(point);
                return;
            }
            for (final char unit : Character.toChars(point)) {
                out.append("\\u").append(String.format(Locale.ROOT, "%04x", (int) unit));
            }
        });
        return out.toString();
    }
}
