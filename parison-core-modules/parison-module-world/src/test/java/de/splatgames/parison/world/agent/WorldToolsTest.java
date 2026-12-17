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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.world.WorldModule;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.agent.ChangeDeclarations;
import de.splatgames.parison.world.api.agent.ChangedDeclarations;
import de.splatgames.parison.world.api.agent.ReadWorldState;
import de.splatgames.parison.world.api.agent.WorldAgents;
import de.splatgames.parison.world.api.agent.WorldState;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableType;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The World module's agent tools: reading the world and replacing its declarations against what was read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WorldToolsTest {

    /**
     * The module under test.
     */
    private static final ModuleTester WORLD = ModuleTester.of(WorldModule.class);

    /**
     * The world document's id.
     */
    private static final String DOCUMENT = "0190a1b2-c3d4-7e5f-8a9b-0000000000d1";

    /**
     * The flag's id.
     */
    private static final String FESTIVAL = "0190a1b2-c3d4-7e5f-8a9b-0000000000d2";

    /**
     * Returns the world: a flag festival, off at the start, and a variable gold, 5 at the start.
     *
     * @return the document
     */
    @NotNull
    private static ProjectDocument<WorldSettings> world() {
        return new ProjectDocument<>(WorldApi.WORLD, DOCUMENT, "World", new WorldSettings(
                WorldSettings.EMPTY.calendar(),
                List.of(new FlagDeclaration(FESTIVAL, "festival", "The village celebrates", false)),
                List.of(new VariableDeclaration("0190a1b2-c3d4-7e5f-8a9b-0000000000d3", "gold", VariableType.INTEGER,
                        "Gold in the chest", new VariableValue.IntegerValue(5))), List.of()));
    }

    /**
     * Reads the world.
     *
     * @return the state
     */
    @NotNull
    private static WorldState read() {
        return WORLD.tool(WorldAgents.STATE_READ).documents(world()).call(new ReadWorldState(Optional.empty()))
                .requireOutput();
    }

    /**
     * Changes the flags.
     *
     * @param flags    the new flags
     * @param replaces the flags they replace
     * @return the run's result
     */
    @NotNull
    private static ToolRunResult<ChangedDeclarations> flags(@NotNull final String flags,
                                                            @NotNull final String replaces) {
        return WORLD.tool(WorldAgents.DECLARATIONS_CHANGE).documents(world()).call(new ChangeDeclarations(
                Optional.of(flags), Optional.of(replaces), Optional.empty(), Optional.empty()));
    }

    /**
     * Reads the declarations and their values at the start of a day.
     */
    @Test
    @DisplayName("reading the world gives its declarations and every value at the start of the day")
    void reads() {
        final WorldState state = read();

        assertThat(state.document()).contains(DOCUMENT);
        assertThat(state.values()).containsEntry("festival", "false").containsEntry("gold", "5");
        assertThat(state.flags()).contains(FESTIVAL, "festival");
        assertThat(state.day()).isZero();
    }

    /**
     * Lists every condition test with the params it takes and an example, so an agent can write a condition.
     */
    @Test
    @DisplayName("reading the world lists every condition test with its params and an example")
    void terms() {
        final WorldState state = read();

        assertThat(state.terms()).containsKeys("core.world/weekday", "core.world/time", "core.world/flag");
        assertThat(state.terms().get("core.world/weekday")).contains("weekdays", "mandatory", "\"term\"",
                "\"params\"");
        assertThat(state.terms().get("core.world/time")).contains("from", "to");
    }

    /**
     * Refuses reading a world the caller may not read.
     */
    @Test
    @DisplayName("a world the caller may not read is refused, and changing it too")
    void hidden() {
        assertThat(WORLD.tool(WorldAgents.STATE_READ).call(new ReadWorldState(Optional.empty())).failure())
                .contains("no world");
        assertThat(WORLD.tool(WorldAgents.DECLARATIONS_CHANGE).call(new ChangeDeclarations(Optional.of("[]"),
                Optional.of("[]"), Optional.empty(), Optional.empty())).edits()).isEmpty();
    }

    /**
     * Adds a flag with a new id and renames one, and says both in words.
     */
    @Test
    @DisplayName("a flag with an empty id is added with a new id, and a key change keeps the id")
    void addsAndRenames() {
        final String read = read().flags();
        final ToolRunResult<ChangedDeclarations> result = flags("[{\"id\":\"" + FESTIVAL + "\",\"key\":\"fair\","
                + "\"description\":\"The village celebrates\",\"start\":false},{\"id\":\"\",\"key\":\"rain\","
                + "\"description\":\"It rains\",\"start\":true}]", read);

        result.applied().assertStored();
        assertThat(result.requireOutput().changes()).anySatisfy(change -> assertThat(change)
                .contains("Renamed the flag festival to fair")).anySatisfy(change -> assertThat(change)
                .contains("Added the flag rain"));
        final WorldSettings after = result.applied().document(WorldApi.WORLD, DOCUMENT);
        assertThat(after.flags()).extracting(FlagDeclaration::key).containsExactly("fair", "rain");
        assertThat(after.flags().getFirst().id()).isEqualTo(FESTIVAL);
        assertThat(StableIds.isValid(after.flags().get(1).id())).isTrue();
        assertThat(after.variables()).isEqualTo(world().content().variables());
    }

    /**
     * Refuses a change against flags that are not the stored ones, and writes nothing.
     */
    @Test
    @DisplayName("a change against flags that changed since they were read is refused and writes nothing")
    void stale() {
        final ToolRunResult<ChangedDeclarations> result = flags("[]", "[]");

        assertThat(result.failure()).startsWith("Nothing was written").contains("world__state_read");
        assertThat(result.edits()).isEmpty();
    }

    /**
     * Refuses invalid declarations as a whole, and writes nothing.
     */
    @Test
    @DisplayName("declarations that are not valid together are refused and nothing is written")
    void invalid() {
        final ToolRunResult<ChangedDeclarations> result = flags("[{\"id\":\"\",\"key\":\"festival\","
                + "\"description\":\"Twice\",\"start\":false},{\"id\":\"" + FESTIVAL + "\",\"key\":\"festival\","
                + "\"description\":\"Once\",\"start\":false}]", read().flags());

        assertThat(result.failure()).startsWith("Nothing was written");
        assertThat(result.edits()).isEmpty();
    }
}
