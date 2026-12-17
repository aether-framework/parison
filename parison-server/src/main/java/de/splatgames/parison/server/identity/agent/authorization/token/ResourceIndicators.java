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

package de.splatgames.parison.server.identity.agent.authorization.token;

import de.splatgames.parison.server.identity.agent.authorization.AgentEndpoints;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The resource indicators of RFC 8707: which resource a client asks a token for, and the one this server issues
 * tokens for.
 *
 * <p>The server protects one resource, its agents' endpoint ({@code <origin>/mcp}), which it may be reached at under
 * more than one origin: the public address an administrator set and the local addresses the server answers on. A
 * client may name the endpoint under any of these origins in the {@code resource} parameter of the authorization and
 * the token request, with or without a trailing slash; naming anything else, or naming more than one resource, is the
 * error {@code invalid_target}. A client that names none gets a token for the endpoint all the same, under the origin
 * it asked through: every token this server issues is bound to it, so a token can never be meant for another
 * server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ResourceIndicators {

    /**
     * The name of the parameter.
     */
    @NotNull
    public static final String PARAMETER = "resource";

    /**
     * The error of a resource this server does not protect.
     */
    @NotNull
    public static final String INVALID_TARGET = "invalid_target";

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private ResourceIndicators() {
    }

    /**
     * Returns the resource of an origin: its agents' endpoint.
     *
     * @param origin the origin, such as the issuer, without a trailing slash
     * @return the resource
     */
    @NotNull
    public static String resource(@NotNull final String origin) {
        return (origin.endsWith("/") ? origin.substring(0, origin.length() - 1) : origin) + AgentEndpoints.MCP;
    }

    /**
     * Returns the origin of a resource: the address in front of the agents' endpoint.
     *
     * @param resource the resource, such as {@code https://parison.example.com/mcp}, with or without a trailing slash
     * @return the origin without a trailing slash, or empty if the text does not name an agents' endpoint
     */
    @NotNull
    public static Optional<String> origin(@NotNull final String resource) {
        final String bare = resource.endsWith("/") ? resource.substring(0, resource.length() - 1) : resource;
        if (!bare.endsWith(AgentEndpoints.MCP) || bare.length() == AgentEndpoints.MCP.length()) {
            return Optional.empty();
        }
        return Optional.of(bare.substring(0, bare.length() - AgentEndpoints.MCP.length()));
    }

    /**
     * Tells whether the value of a {@code resource} parameter is acceptable.
     *
     * <p>One server can be reached under more than one origin: its public address and the local addresses it answers
     * on. Every one of them names the same resource, so the caller decides which origins are this server's own.
     *
     * @param requested the parameter's value as a request converter keeps it: absent, one text, or several texts as
     *                  an array or a collection
     * @param own       tells whether an origin is one of this server's own
     * @return {@code true} if the parameter is absent or names the agents' endpoint of one of the server's own origins,
     *         once
     */
    public static boolean acceptable(@Nullable final Object requested, @NotNull final Predicate<String> own) {
        if (requested == null) {
            return true;
        }
        return single(requested).flatMap(ResourceIndicators::origin).filter(own).isPresent();
    }

    /**
     * Returns the resource a token is bound to: the one the client named, without a trailing slash, or the given one
     * when the client named none.
     *
     * @param requested the parameter's value as a request converter keeps it, already found
     *                  {@linkplain #acceptable(Object, Predicate) acceptable}
     * @param fallback  the resource of the origin the request came through
     * @return the resource
     */
    @NotNull
    public static String bound(@Nullable final Object requested, @NotNull final String fallback) {
        if (requested == null) {
            return fallback;
        }
        return single(requested).flatMap(ResourceIndicators::origin).map(ResourceIndicators::resource)
                .orElse(fallback);
    }

    /**
     * Returns the one text a parameter's value holds.
     *
     * @param requested the value: one text, or several texts as an array or a collection
     * @return the text, or empty if the value holds none or more than one
     */
    @NotNull
    private static Optional<String> single(@NotNull final Object requested) {
        final List<?> values;
        if (requested instanceof final Object[] array) {
            values = List.of(array);
        } else if (requested instanceof final Collection<?> collection) {
            values = List.copyOf(collection);
        } else {
            values = List.of(requested);
        }
        return values.size() == 1 && values.getFirst() instanceof final String value ? Optional.of(value)
                : Optional.empty();
    }
}
