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

package de.splatgames.parison.server.platform.mcp.content;

import de.splatgames.parison.server.common.actor.Actor;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Lists and reads the resources an actor may see.
 *
 * <p>Implementations are thread-safe and pass every list and read through the actor's effective access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RegisteredResourceTemplate
 */
public interface ResourceRegistry {

    /**
     * Lists the resource templates an actor may use.
     *
     * @param actor the agent and its person
     * @return the templates, sorted by address
     */
    @NotNull
    @Unmodifiable
    List<RegisteredResourceTemplate> templates(@NotNull final Actor actor);

    /**
     * Lists one page of the resources an actor may read.
     *
     * @param actor  the agent and its person
     * @param cursor the cursor of the page, or {@code null} for the first
     * @return the page
     */
    @NotNull
    ResourcePage list(@NotNull final Actor actor, @Nullable final String cursor);

    /**
     * Reads one resource.
     *
     * @param actor the agent and its person
     * @param uri   the resource's address
     * @return the content
     * @throws IllegalArgumentException if there is no such resource for the actor; a hidden one reads exactly as a
     *                                  missing one
     */
    @NotNull
    ResourceRead read(@NotNull final Actor actor, @NotNull final URI uri);

    /**
     * Suggests values for one variable of an address template while the person types.
     *
     * @param actor    the agent and its person
     * @param template the address template, as {@link #templates(Actor)} lists it
     * @param variable the variable's name
     * @param prefix   what the person typed so far
     * @param known    the values of the template's other variables the client already knows, by name
     * @return at most 100 values, best first; none by default
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    default List<String> complete(@NotNull final Actor actor,
                                  @NotNull final String template,
                                  @NotNull final String variable,
                                  @NotNull final String prefix,
                                  @NotNull final Map<String, String> known) {
        return List.of();
    }
}
