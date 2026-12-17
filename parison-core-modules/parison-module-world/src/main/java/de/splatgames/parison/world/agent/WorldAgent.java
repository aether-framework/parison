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


package de.splatgames.parison.world.agent;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.agent.WorldAgents;
import de.splatgames.parison.world.api.settings.WorldSettings;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Declares the World module's agent tools, and holds what they share: finding the world document the caller may
 * read and turning settings into their stored JSON and back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorldAgent {

    /**
     * The stored form of the settings, the codec of the world document.
     */
    private static final Codec<WorldSettings> CODEC = RecordCodecs.derive(WorldSettings.class);

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private WorldAgent() {
    }

    /**
     * Declares the tools.
     *
     * @param module the module's declaration
     */
    public static void declare(@NotNull final ModuleSpec module) {
        module.tool(WorldAgents.STATE_READ, new StateReadTool())
                .title("Read the world")
                .description("Returns the game calendar, the declared flags and variables as JSON text, the "
                        + "situation inputs other modules add, and the weekday, period and every flag and variable "
                        + "value at the start of a game day, and every condition test with the params it takes "
                        + "and an example condition.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(WorldAgents.DECLARATIONS_CHANGE, new DeclarationsChangeTool())
                .title("Change flags and variables")
                .description("Replaces the declared flags, the declared variables or both, each given whole as a "
                        + "JSON array together with the array it replaces exactly as read. A declaration keeps its "
                        + "id, so conditions keep reading it when its key changes; an empty id adds one.")
                .intent(ToolIntent.CHANGE)
                .documents(WorldApi.WORLD);
    }

    /**
     * Returns the world document the caller may read.
     *
     * @param call the call
     * @return the document
     * @throws ToolFailure if the caller may read none
     */
    @NotNull
    static ProjectDocument<WorldSettings> world(@NotNull final ToolCall<?> call) throws ToolFailure {
        return call.documents().documents(WorldApi.WORLD).stream().findFirst()
                .orElseThrow(() -> new ToolFailure("There is no world you may read in this project"));
    }

    /**
     * Encodes settings in their stored form.
     *
     * @param settings the settings
     * @return the stored JSON
     */
    @NotNull
    static JsonNode encode(@NotNull final WorldSettings settings) {
        return CODEC.encodeStart(JsonNodeOps.INSTANCE, settings).getOrThrow(IllegalStateException::new);
    }

    /**
     * Decodes settings from their stored form.
     *
     * @param json the stored JSON
     * @return the settings, or the reason they are not valid
     */
    @NotNull
    static DataResult<WorldSettings> decode(@NotNull final JsonNode json) {
        try {
            return CODEC.parse(JsonNodeOps.INSTANCE, json);
        } catch (final RuntimeException invalid) {
            return DataResult.error(String.valueOf(invalid.getMessage()));
        }
    }
}
