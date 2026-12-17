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


package de.splatgames.parison.server.platform.mcp.protocol;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Turns JSON trees into the plain Java values the SDK's types hold: maps, lists, strings, numbers, booleans and
 * {@code null}.
 *
 * <p>Objects keep the order of their properties and numbers keep their exact Java type ({@code int}, {@code long},
 * {@code BigInteger}, {@code double}, {@code BigDecimal}), so a value written back is the value that was read.
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PlainJson {

    /**
     * Not instantiable.
     */
    private PlainJson() {
    }

    /**
     * Converts a JSON object.
     *
     * @param node the object
     * @return the map; empty if the node is no object
     */
    @NotNull
    public static Map<String, Object> object(@NotNull final JsonNode node) {
        final Map<String, Object> map = new LinkedHashMap<>();
        if (node.isObject()) {
            for (final Map.Entry<String, JsonNode> property : node.properties()) {
                map.put(property.getKey(), value(property.getValue()));
            }
        }
        return map;
    }

    /**
     * Converts any JSON value.
     *
     * @param node the value
     * @return the plain value, {@code null} for JSON {@code null} or a missing node
     */
    @Nullable
    public static Object value(@NotNull final JsonNode node) {
        if (node.isObject()) {
            return object(node);
        }
        if (node.isArray()) {
            final List<Object> list = new ArrayList<>();
            for (final JsonNode element : node) {
                list.add(value(element));
            }
            return list;
        }
        if (node.isString()) {
            return node.asString();
        }
        if (node.isNumber()) {
            return node.numberValue();
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        return null;
    }
}
