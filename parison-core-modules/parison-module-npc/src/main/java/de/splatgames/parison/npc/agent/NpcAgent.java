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


package de.splatgames.parison.npc.agent;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.agent.NpcAgents;
import org.jetbrains.annotations.NotNull;

/**
 * Declares what the Characters module offers agents: its tools, its prompt and its resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NpcAgent {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private NpcAgent() {
    }

    /**
     * Declares the tools, the prompt and the resources.
     *
     * @param module the module's declaration
     */
    public static void declare(@NotNull final ModuleSpec module) {
        module.tool(NpcAgents.CHARACTERS_READ, new CharactersReadTool())
                .title("Read characters")
                .description("Lists characters and archetypes, by id or by a text in their name or export key. "
                        + "Every value says whether it is the document's own, inherited from an archetype (and "
                        + "which), or unset; values are JSON text in their stored form. The name and description "
                        + "come with their text and the Translation row they live in.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(NpcAgents.CHARACTER_ADD, new CharacterAddTool())
                .title("Add a character")
                .description("Adds a character or an archetype with nothing set, optionally inheriting every value "
                        + "from an archetype. The export key is derived from the name unless one is given.")
                .intent(ToolIntent.ADD)
                .documents(NpcApi.CHARACTER, NpcApi.ARCHETYPE);
        module.tool(NpcAgents.CHARACTER_CHANGE, new CharacterChangeTool())
                .title("Change a character")
                .description("Changes values, the name and description texts, the export key or the archetype of "
                        + "one character or archetype. Every value change names the own value it replaces as read. "
                        + "Changing an inherited value gives the document its own value and never changes the "
                        + "archetype; leaving out the new value gives the own value up so the archetype's shows "
                        + "again. The conditions in a schedule are tests such as {\"all\": [{\"term\": "
                        + "\"core.world/weekday\", \"subject\": \"here\", \"params\": {\"weekdays\": "
                        + "[\"sunday\"]}}]}; world__state_read lists every test with the params it takes, and a "
                        + "condition the call adds or changes with an unknown test or a missing param is refused. "
                        + "One change that cannot be made refuses the whole call.")
                .intent(ToolIntent.CHANGE)
                .documents(NpcApi.CHARACTER, NpcApi.ARCHETYPE);
        module.tool(NpcAgents.SCHEDULE_READ, new ScheduleReadTool())
                .title("Simulate a day")
                .description("Simulates one game day of some or all characters under assumed flags, variables and "
                        + "inputs: where each one is when, with which plan, and what went wrong.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.prompt(NpcAgents.REVIEW_CHARACTER, new ReviewCharacterPrompt())
                .title("Review a character")
                .description("Reviews one character's values, schedule, texts and relations and reports before "
                        + "changing anything")
                .complete("character", (prefix, documents) -> AgentDocuments.all(documents).stream()
                        .map(ProjectDocument::id).filter(id -> id.startsWith(prefix)).limit(100).toList());
        module.resource(NpcAgents.CHARACTER_JSON, new CharacterFileResource(false))
                .title("Character as JSON")
                .description("A character or an archetype in the canonical JSON the exporter writes");
        module.resource(NpcAgents.CHARACTER_SHEET, new CharacterFileResource(true))
                .title("Character sheet")
                .description("A character as the readable sheet for writers, voice actors and artists");
    }
}
