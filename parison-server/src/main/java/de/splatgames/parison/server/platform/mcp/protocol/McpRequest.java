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

import de.splatgames.parison.server.common.actor.Actor;
import io.modelcontextprotocol.common.McpTransportContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What the endpoint learned about one request before the protocol adapters handle it: the agent it acts as and the
 * call's cancellation.
 *
 * <p>The endpoint puts it on the servlet request; the adapters' context extractor carries it into the SDK's
 * transport context, where the tool handlers read it. Nothing reads the security context a second time, so the
 * adapters act as exactly the agent the endpoint checked.
 *
 * @param actor        the agent
 * @param cancellation the call's cancellation
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record McpRequest(@NotNull Actor actor, @NotNull RequestCancellation cancellation) {

    /**
     * The key of the request in the servlet request's attributes and in the transport context.
     */
    @NotNull
    public static final String KEY = McpRequest.class.getName();

    /**
     * Validates the components.
     *
     * @throws IllegalArgumentException if {@code actor} is not an agent
     * @throws NullPointerException     if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public McpRequest {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(cancellation, "cancellation");
        if (!actor.isAgent()) {
            throw new IllegalArgumentException("Only agents reach the protocol adapters");
        }
    }

    /**
     * Carries a servlet request's {@link McpRequest} into a transport context.
     *
     * @param request the servlet request
     * @return the transport context; empty if the endpoint set no request, which the adapters refuse
     */
    @NotNull
    public static McpTransportContext context(@NotNull final HttpServletRequest request) {
        return request.getAttribute(KEY) instanceof final McpRequest found
                ? McpTransportContext.create(Map.of(KEY, found)) : McpTransportContext.EMPTY;
    }

    /**
     * Reads the request from a transport context.
     *
     * @param context the transport context
     * @return the request
     * @throws IllegalStateException if the context carries none, which happens only if something other than the
     *                               endpoint reached an adapter
     */
    @NotNull
    public static McpRequest of(@NotNull final McpTransportContext context) {
        if (context.get(KEY) instanceof final McpRequest found) {
            return found;
        }
        throw new IllegalStateException("A protocol adapter was reached without the endpoint's checks");
    }
}
