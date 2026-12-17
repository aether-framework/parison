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

package de.splatgames.parison.npc.api.agent;

import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.schedule.simulate.SimulateResult;
import org.jetbrains.annotations.NotNull;

/**
 * What the Characters module offers agents: its tools, its prompt and its resources.
 *
 * <h2>Tools</h2>
 * An agent lists characters and archetypes with {@link #CHARACTERS_READ}: every value with where it comes from (the
 * character's own, or inherited from an archetype), the name and description texts with the Translation row they live
 * in, and the team fields. {@link #CHARACTER_ADD} adds a character or an archetype, {@link #CHARACTER_CHANGE} changes
 * one, and {@link #SCHEDULE_READ} simulates a game day: who goes where, with which plan, and what went wrong.
 *
 * <h2>Inherited values</h2>
 * A character shows the values of its archetype until it has its own. Changing an inherited value never changes the
 * archetype: the character gets its own value (an override), and the result says so in words. Giving up an own value
 * lets the character follow the archetype again.
 *
 * <h2>Texts</h2>
 * A character's name and description live as rows of a Translation table that belong to the character. They are
 * written with {@link #CHARACTER_CHANGE}, never by writing the reference to the row: a reference written by hand is
 * refused with a pointer to the tool.
 *
 * <h2>Prompt and resources</h2>
 * {@link #REVIEW_CHARACTER} asks a model to review one character with these tools before changing anything;
 * {@link #CHARACTER_JSON} is a character in the canonical JSON the exporter writes, and {@link #CHARACTER_SHEET} the
 * readable sheet for writers, voice actors and artists.
 *
 * <p>Whether a change is stored at once or waits as a suggestion is decided by Parison for every change, by the
 * connection's mode and the project's policy, as for every other agent tool. The class only holds constants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NpcAgents {

    /**
     * Lists characters and archetypes with their values and where each comes from, {@code core.npc.characters_read}.
     */
    @NotNull
    public static final ToolRef<ReadCharacters, FoundCharacters> CHARACTERS_READ =
            ToolRef.of(NpcApi.ID, "characters_read", 1, ReadCharacters.class, FoundCharacters.class);

    /**
     * Adds a character or an archetype, {@code core.npc.character_add}.
     */
    @NotNull
    public static final ToolRef<AddCharacter, AddedCharacter> CHARACTER_ADD =
            ToolRef.of(NpcApi.ID, "character_add", 1, AddCharacter.class, AddedCharacter.class);

    /**
     * Changes values, texts, the export key or the archetype of a character or an archetype,
     * {@code core.npc.character_change}.
     */
    @NotNull
    public static final ToolRef<ChangeCharacter, ChangedCharacter> CHARACTER_CHANGE =
            ToolRef.of(NpcApi.ID, "character_change", 1, ChangeCharacter.class, ChangedCharacter.class);

    /**
     * Simulates one game day of characters, {@code core.npc.schedule_read}: the same answer as the day simulation of
     * the character editor.
     */
    @NotNull
    public static final ToolRef<ReadSchedule, SimulateResult> SCHEDULE_READ =
            ToolRef.of(NpcApi.ID, "schedule_read", 1, ReadSchedule.class, SimulateResult.class);

    /**
     * Asks a model to review one character and report before changing anything, {@code core.npc.review_character}.
     */
    @NotNull
    public static final PromptRef<CharacterArguments> REVIEW_CHARACTER =
            PromptRef.of(NpcApi.ID, "review_character", 1, CharacterArguments.class);

    /**
     * One character or archetype as canonical JSON, {@code characters/{character}.json}.
     */
    @NotNull
    public static final ResourceRef CHARACTER_JSON =
            ResourceRef.of(NpcApi.ID, "character_json", "characters/{character}.json", "application/json");

    /**
     * One character as the readable sheet, {@code characters/{character}.html}.
     */
    @NotNull
    public static final ResourceRef CHARACTER_SHEET =
            ResourceRef.of(NpcApi.ID, "character_sheet", "characters/{character}.html", "text/html");

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private NpcAgents() {
    }
}
