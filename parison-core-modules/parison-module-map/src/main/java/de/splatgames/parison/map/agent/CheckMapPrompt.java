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

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.agent.MapAgent;
import de.splatgames.parison.map.api.agent.MapChecking.CheckMap;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.prompt.PromptCall;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.prompt.PromptProvider;
import de.splatgames.parison.module.api.tool.ToolFailure;
import org.jetbrains.annotations.NotNull;

/**
 * The prompt {@link MapAgent#CHECK_MAP}: asks a model to check one map with the Map module's tools and to report
 * what it finds before it changes anything.
 *
 * <p>The prompt names the map and the tools by the names agents see; it attaches no file, so it works for a map of
 * any size. Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CheckMapPrompt implements PromptProvider<CheckMap> {

    /**
     * Creates the prompt.
     */
    public CheckMapPrompt() {
        // Stateless.
    }

    /**
     * Writes the request to check a map.
     *
     * @param call the call with the map's id
     * @return one user message
     * @throws ToolFailure if the caller has no such map to read
     */
    @NotNull
    @Override
    public PromptMessages render(@NotNull final PromptCall<CheckMap> call) throws ToolFailure {
        final String id = call.input().map();
        for (final ListedDocument map : call.listed(MapApi.MAP)) {
            if (map.id().equals(id)) {
                return PromptMessages.user("Check the map \"" + map.name() + "\" (id " + map.id() + ").\n\n"
                        + "1. Read its layers and tilesets with map__map_read.\n"
                        + "2. List what its checks find with map__problems_list.\n"
                        + "3. Look at the objects with map__objects_read, and at the cells around each problem "
                        + "with map__cells_read, region by region.\n\n"
                        + "Report every problem with where it is (layer, object or cell), why it matters for the "
                        + "game, and what you would change. Change nothing until I agree.");
            }
        }
        throw new ToolFailure("There is no map " + id + " you may read");
    }
}
