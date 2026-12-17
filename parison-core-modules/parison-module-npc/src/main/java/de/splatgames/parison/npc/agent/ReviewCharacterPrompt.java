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

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.prompt.PromptCall;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.prompt.PromptProvider;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.agent.CharacterArguments;
import de.splatgames.parison.npc.api.agent.NpcAgents;
import de.splatgames.parison.npc.api.character.CharacterContent;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Asks a model to review one character or archetype with the Characters tools and to report before changing anything.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReviewCharacterPrompt implements PromptProvider<CharacterArguments> {

    /**
     * Creates the prompt.
     */
    ReviewCharacterPrompt() {
    }

    /**
     * Writes the request.
     *
     * @param call the call with the document's id
     * @return one user message, with the character's canonical JSON attached
     * @throws ToolFailure if the caller may read no such document
     */
    @NotNull
    @Override
    public PromptMessages render(@NotNull final PromptCall<CharacterArguments> call) throws ToolFailure {
        final String id = call.input().character();
        final ProjectDocument<CharacterContent> document = AgentDocuments.find(call.documents(), id)
                .orElseThrow(() -> new ToolFailure("There is no character or archetype " + id + " you may read"));
        final String what = document.type().equals(NpcApi.ARCHETYPE) ? "archetype" : "character";
        return PromptMessages.user("Review the " + what + " \"" + document.name() + "\" (id " + id + ").\n\n"
                + "1. Read it with npc__characters_read: every value says whether it is its own or inherited from "
                + "an archetype.\n"
                + "2. Simulate a few game days of it with npc__schedule_read, and read the world's calendar, flags "
                + "and variables with world__state_read.\n"
                + "3. Look at its name and description texts and at its relations to other characters.\n\n"
                + call.input().focus().map(focus -> "Look above all at: " + focus + "\n\n").orElse("")
                + "Report what does not fit the game: a schedule that leaves the character nowhere, a relation that "
                + "contradicts the other side, a text that does not match the role. Say for every finding whether "
                + "the value is the " + what + "'s own or inherited; changing an inherited value gives the " + what
                + " its own value and leaves the archetype as it is. Change nothing until I agree.")
                .resource(NpcAgents.CHARACTER_JSON.uri(call.project(), Map.of("character", id)));
    }
}
