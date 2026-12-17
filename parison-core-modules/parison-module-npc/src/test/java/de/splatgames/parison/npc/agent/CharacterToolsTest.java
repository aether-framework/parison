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

import static de.splatgames.parison.npc.agent.AgentProject.MIRA;
import static de.splatgames.parison.npc.agent.AgentProject.VILLAGER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.prompt.PromptMessage;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.agent.AddCharacter;
import de.splatgames.parison.npc.api.agent.AddedCharacter;
import de.splatgames.parison.npc.api.agent.ChangeCharacter;
import de.splatgames.parison.npc.api.agent.ChangedCharacter;
import de.splatgames.parison.npc.api.agent.CharacterArguments;
import de.splatgames.parison.npc.api.agent.FoundCharacters;
import de.splatgames.parison.npc.api.agent.NpcAgents;
import de.splatgames.parison.npc.api.agent.ReadCharacters;
import de.splatgames.parison.npc.api.agent.ReadSchedule;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.translation.TranslationModule;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The Characters module's agent tools, prompt and resources: what they read, what they write, and what a caller who
 * may not see a document, an archetype or a Translation row learns of it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterToolsTest {

    /**
     * The module under test.
     */
    private static final ModuleTester NPC = ModuleTester.of(NpcModule.class);

    /**
     * Reads documents with the given rows visible.
     *
     * @param rows      whether the rows are visible
     * @param ids       the ids to read; empty for all
     * @param documents the documents the caller sees
     * @return the run's result
     */
    @NotNull
    private static ToolRunResult<FoundCharacters> read(final boolean rows, @NotNull final List<String> ids,
                                                       @NotNull final ProjectDocument<?>... documents) {
        return NPC.tool(NpcAgents.CHARACTERS_READ).documents(documents)
                .services(AgentProject.strings(rows, List.of(documents)))
                .call(new ReadCharacters(ids, Optional.empty(), Optional.empty()));
    }

    /**
     * Changes a document.
     *
     * @param input     the change
     * @param documents the documents the caller sees
     * @return the run's result
     */
    @NotNull
    private static ToolRunResult<ChangedCharacter> change(@NotNull final ChangeCharacter input,
                                                          @NotNull final ProjectDocument<?>... documents) {
        return NPC.tool(NpcAgents.CHARACTER_CHANGE).documents(documents)
                .services(AgentProject.strings(true, List.of(documents))).call(input);
    }

    /**
     * Returns one value a read reports.
     *
     * @param found the document read
     * @param slot  the slot
     * @return the value
     */
    @NotNull
    private static FoundCharacters.Value value(@NotNull final FoundCharacters.Found found,
                                               @NotNull final String slot) {
        return found.values().stream().filter(value -> value.slot().equals(slot)).findFirst().orElseThrow();
    }

    /**
     * Tells whether a value is reported own, inherited or unset, with its owner and stored JSON.
     */
    @Test
    @DisplayName("a read tells own, inherited and unset values apart and names the owner")
    void readsOwnAndInherited() {
        final FoundCharacters found = read(true, List.of(MIRA), AgentProject.villager(), AgentProject.mira())
                .requireOutput();

        final FoundCharacters.Found mira = found.characters().getFirst();
        assertThat(value(mira, "role")).isEqualTo(new FoundCharacters.Value("role", "own", Optional.empty(),
                Optional.of("\"merchant\"")));
        assertThat(value(mira, "walkSpeed")).isEqualTo(new FoundCharacters.Value("walkSpeed", "inherited",
                Optional.of(VILLAGER), Optional.of("1.5")));
        assertThat(value(mira, "homes").from()).isEqualTo("unset");
        assertThat(value(mira, "homes").value()).isEmpty();
        assertThat(mira.texts()).filteredOn(text -> text.slot().equals("name")).singleElement()
                .satisfies(text -> {
                    assertThat(text.from()).isEqualTo("own");
                    assertThat(text.text()).contains(AgentProject.TEXT);
                });
        assertThat(mira.broken()).isEmpty();
    }

    /**
     * Shows a hidden archetype as a break and nothing of its values, and refuses reading it by id.
     */
    @Test
    @DisplayName("an archetype the caller may not read leaks neither its values nor its key")
    void hiddenArchetype() {
        final FoundCharacters.Found mira = read(true, List.of(), AgentProject.mira()).requireOutput().characters()
                .getFirst();

        assertThat(mira.broken()).isPresent();
        assertThat(value(mira, "walkSpeed").from()).isEqualTo("unset");
        assertThat(value(mira, "walkSpeed").value()).isEmpty();
        assertThat(mira.toString()).doesNotContain("farmer", "1.5", "villager");
        final ToolRunResult<FoundCharacters> byId = read(true, List.of(VILLAGER), AgentProject.mira());
        assertThat(byId.failed()).isTrue();
        assertThat(byId.failure()).contains("no character or archetype");
    }

    /**
     * Reports no text for a row the caller may not read.
     */
    @Test
    @DisplayName("a Translation row the caller may not read gives no text")
    void hiddenRow() {
        final FoundCharacters.Found mira = read(false, List.of(MIRA), AgentProject.villager(), AgentProject.mira())
                .requireOutput().characters().getFirst();

        assertThat(mira.texts()).allSatisfy(text -> assertThat(text.text()).isEmpty());
        assertThat(mira.toString()).doesNotContain(AgentProject.TEXT);
    }

    /**
     * Adds a character that inherits, with a free key.
     */
    @Test
    @DisplayName("adding a character derives a free key and inherits from a visible archetype")
    void adds() {
        final ToolRunResult<AddedCharacter> result = NPC.tool(NpcAgents.CHARACTER_ADD)
                .documents(AgentProject.villager(), AgentProject.mira())
                .call(new AddCharacter("Mira", Optional.empty(), Optional.of(VILLAGER), Optional.empty(),
                        Optional.empty()));

        final AddedCharacter added = result.requireOutput();
        result.applied().assertStored();
        final CharacterContent content = result.applied().document(NpcApi.CHARACTER, added.id());
        assertThat(content.key()).isEqualTo(added.key()).isNotEqualTo("mira");
        assertThat(content.inherits()).contains(ArchetypeRef.of(VILLAGER));
        assertThat(content.values().role()).isEmpty();
    }

    /**
     * Refuses inheriting from an archetype the caller may not read, and creates nothing.
     */
    @Test
    @DisplayName("adding a character under a hidden archetype is refused and creates nothing")
    void addUnderHidden() {
        final ToolRunResult<AddedCharacter> result = NPC.tool(NpcAgents.CHARACTER_ADD)
                .documents(AgentProject.mira())
                .call(new AddCharacter("Tom", Optional.empty(), Optional.of(VILLAGER), Optional.empty(),
                        Optional.empty()));

        assertThat(result.failed()).isTrue();
        assertThat(result.edits()).isEmpty();
    }

    /**
     * Gives the character an own value for an inherited one and says so, leaving the archetype alone.
     */
    @Test
    @DisplayName("changing an inherited value creates an override, says so, and leaves the archetype unchanged")
    void override() {
        final ToolRunResult<ChangedCharacter> result = change(new ChangeCharacter(MIRA, Optional.empty(),
                Optional.empty(), List.of(new ChangeCharacter.ValueChange("walkSpeed", Optional.empty(),
                Optional.of("2.5"))), List.of()), AgentProject.villager(), AgentProject.mira());

        result.applied().assertStored();
        assertThat(result.requireOutput().changes()).singleElement().asString()
                .contains("inherited from the archetype", "own value", "archetype is unchanged");
        assertThat(result.applied().document(NpcApi.CHARACTER, MIRA).values().walkSpeed()).contains(2.5);
        assertThat(result.applied().document(NpcApi.ARCHETYPE, VILLAGER))
                .isEqualTo(AgentProject.villager().content());
    }

    /**
     * Gives up an own value so the archetype's shows again, and says so.
     */
    @Test
    @DisplayName("giving up an own value says the archetype's value shows again")
    void reset() {
        final ToolRunResult<ChangedCharacter> result = change(new ChangeCharacter(MIRA, Optional.empty(),
                Optional.empty(), List.of(new ChangeCharacter.ValueChange("role", Optional.of("\"merchant\""),
                Optional.empty())), List.of()), AgentProject.villager(), AgentProject.mira());

        result.applied().assertStored();
        assertThat(result.requireOutput().changes()).singleElement().asString().contains("follows the archetype");
        assertThat(result.applied().document(NpcApi.CHARACTER, MIRA).values().role()).isEmpty();
    }

    /**
     * Refuses a change whose replaced value is not the stored one, and writes nothing.
     */
    @Test
    @DisplayName("a change against a value that is not the stored one is refused and writes nothing")
    void staleReplaces() {
        final ToolRunResult<ChangedCharacter> result = change(new ChangeCharacter(MIRA, Optional.empty(),
                Optional.empty(), List.of(new ChangeCharacter.ValueChange("role", Optional.of("\"farmer\""),
                Optional.of("\"smith\""))), List.of()), AgentProject.villager(), AgentProject.mira());

        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).startsWith("Nothing was written");
        assertThat(result.edits()).isEmpty();
    }

    /**
     * Lets the archetype guard refuse a cycle, so the agent reads the refusal and nothing is stored.
     */
    @Test
    @DisplayName("an archetype cycle is refused by the same guard as a save, readable, and stores nothing")
    void cycleRefusedByGuard() {
        final String elder = "0190a1b2-c3d4-7e5f-8a9b-0000000000b1";
        final ProjectDocument<CharacterContent> elderDocument = new ProjectDocument<>(NpcApi.ARCHETYPE, elder,
                "Elder", AgentProject.content("elder", Optional.of(VILLAGER),
                        CharacterValues.INHERIT_ALL));

        final ToolRunResult<ChangedCharacter> result = change(new ChangeCharacter(VILLAGER, Optional.empty(),
                Optional.of(elder), List.of(), List.of()), AgentProject.villager(), elderDocument,
                AgentProject.mira());

        assertThat(result.applied().guardRefusals()).singleElement().asString().isNotBlank();
        assertThat(result.applied().stored()).isFalse();
        assertThat(result.applied().document(NpcApi.ARCHETYPE, VILLAGER).inherits()).isEmpty();
    }

    /**
     * Refuses a text change where the text action cannot reach Translation, with the reason, and writes nothing, not
     * even the value change that came with it.
     */
    @Test
    @DisplayName("a text change Translation cannot take is refused whole, with the reason")
    void textWithoutTranslation() {
        final ToolRunResult<ChangedCharacter> result = change(new ChangeCharacter(MIRA, Optional.empty(),
                Optional.empty(), List.of(new ChangeCharacter.ValueChange("walkSpeed", Optional.empty(),
                Optional.of("2.0"))), List.of(new ChangeCharacter.TextChange("name",
                Optional.of(AgentProject.TEXT), "Mira"))), AgentProject.villager(), AgentProject.mira());

        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).contains("Nothing was written", "core.translation");
        assertThat(result.edits()).isEmpty();
    }

    /**
     * Writes a new own text through the text action: Translation creates the row in its own table, the character
     * links it, and both land together with the value change as one call.
     */
    @Test
    @DisplayName("a text change runs the text action: Translation's row and the character's link land together")
    void textThroughTheAction() {
        final ToolRunResult<ChangedCharacter> result = NPC.reading(TranslationModule.class)
                .tool(NpcAgents.CHARACTER_CHANGE).documents(AgentProject.villager(), AgentProject.mira())
                .call(new ChangeCharacter(MIRA, Optional.empty(), Optional.empty(), List.of(
                        new ChangeCharacter.ValueChange("walkSpeed", Optional.empty(), Optional.of("2.0"))),
                        List.of(new ChangeCharacter.TextChange("description", Optional.empty(),
                                "Trades by the harbor"))));

        assertThat(result.failed()).as("%s", result.failure()).isFalse();
        result.applied().assertStored();
        assertThat(result.applied().document(NpcApi.CHARACTER, MIRA).values().description())
                .as("the character links its own row").isPresent();
        assertThat(result.applied().created()).as("Translation made the table of character texts").hasSize(1);
        assertThat(result.applied().document(TranslationModule.TABLE, result.applied().created().getFirst().id())
                .entries()).as("the row holds the text").hasSize(1);
        assertThat(result.edits().toString()).contains("Trades by the harbor");
    }

    /**
     * Refuses changing a document the caller may not read.
     */
    @Test
    @DisplayName("changing a hidden document is refused as if it did not exist")
    void changeHidden() {
        final ToolRunResult<ChangedCharacter> result = change(new ChangeCharacter(VILLAGER, Optional.of("x"),
                Optional.empty(), List.of(), List.of()), AgentProject.mira());

        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).contains("no character or archetype");
    }

    /**
     * Lists and reads the canonical JSON and the sheet, and forgets a hidden document.
     *
     * @throws ToolFailure never
     */
    @Test
    @DisplayName("the JSON and sheet resources list what is readable and forget what is hidden")
    void resources() throws ToolFailure {
        NPC.resource(NpcAgents.CHARACTER_JSON).documents(AgentProject.villager(), AgentProject.mira())
                .assertListedReadable();
        NPC.resource(NpcAgents.CHARACTER_JSON).documents(AgentProject.villager(), AgentProject.mira())
                .assertForgets(AgentProject.villager());
        NPC.resource(NpcAgents.CHARACTER_SHEET).documents(AgentProject.villager(), AgentProject.mira())
                .assertListedReadable();
        NPC.resource(NpcAgents.CHARACTER_SHEET).documents(AgentProject.villager(), AgentProject.mira())
                .assertForgets(AgentProject.mira());
        assertThat(NPC.resource(NpcAgents.CHARACTER_JSON).documents(AgentProject.mira())
                .read(Map.of("character", MIRA)).toString()).doesNotContain("farmer");
    }

    /**
     * Renders the review prompt with the JSON resource, and refuses a hidden character.
     *
     * @throws ToolFailure never for the visible character
     */
    @Test
    @DisplayName("the review prompt names the read tools and refuses a hidden character")
    void prompt() throws ToolFailure {
        final List<PromptMessage> messages = NPC.prompt(NpcAgents.REVIEW_CHARACTER)
                .documents(AgentProject.villager(), AgentProject.mira())
                .render(new CharacterArguments(MIRA, Optional.empty())).messages();

        assertThat(messages.getFirst().text()).contains("npc__characters_read", "npc__schedule_read");
        assertThat(messages).anySatisfy(message -> assertThat(message.resource()).isNotNull());
        assertThatThrownBy(() -> NPC.prompt(NpcAgents.REVIEW_CHARACTER).documents(AgentProject.mira())
                .render(new CharacterArguments(VILLAGER, Optional.empty()))).isInstanceOf(ToolFailure.class);
    }

    /**
     * Refuses simulating a hidden character before anything else, and a project without the world.
     */
    @Test
    @DisplayName("simulating a hidden character is refused, and so is simulating without World and Maps")
    void schedule() {
        final ToolRunResult<?> hidden = NPC.tool(NpcAgents.SCHEDULE_READ).documents(AgentProject.villager())
                .call(new ReadSchedule(0, Map.of(), Map.of(), Map.of(), List.of(MIRA)));
        assertThat(hidden.failure()).contains("no character " + MIRA);

        final ToolRunResult<?> alone = NPC.tool(NpcAgents.SCHEDULE_READ).documents(AgentProject.mira())
                .call(new ReadSchedule(0, Map.of(), Map.of(), Map.of(), List.of(MIRA)));
        assertThat(alone.failure()).contains("World and the Maps");
    }
}
