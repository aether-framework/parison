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
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Lists and renders the prompts an actor may use.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RegisteredPrompt
 */
public interface PromptRegistry {

    /**
     * Lists the prompts an actor may use.
     *
     * @param actor the agent and its person
     * @return the prompts, sorted by name
     */
    @NotNull
    @Unmodifiable
    List<RegisteredPrompt> visible(@NotNull final Actor actor);

    /**
     * Renders a prompt.
     *
     * @param actor     the agent and its person
     * @param name      the prompt's published name
     * @param arguments the arguments by name
     * @return the rendered prompt
     * @throws IllegalArgumentException if there is no such prompt for the actor, or a required argument is missing
     */
    @NotNull
    RenderedPrompt render(@NotNull final Actor actor,
                          @NotNull final String name,
                          @NotNull final Map<String, String> arguments);

    /**
     * Suggests values for one argument of a prompt while the person types.
     *
     * @param actor     the agent and its person
     * @param name      the prompt's published name
     * @param argument  the argument's name
     * @param prefix    what the person typed so far
     * @param arguments the values of the prompt's other arguments the client already knows, by name
     * @return at most 100 values, best first; none by default
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    default List<String> complete(@NotNull final Actor actor,
                                  @NotNull final String name,
                                  @NotNull final String argument,
                                  @NotNull final String prefix,
                                  @NotNull final Map<String, String> arguments) {
        return List.of();
    }
}
