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
import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.agent.ChangeCharacter;
import de.splatgames.parison.npc.api.agent.ChangedCharacter;
import de.splatgames.parison.npc.api.agent.NpcAgents;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.service.WorldService;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.npc.api.character.CharacterContent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SplittableRandom;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/**
 * The agent's schedule changes and the conditions in them: a condition the call adds or changes must name tests an
 * active module provides, with the values they require, or the whole call writes nothing and says why.
 *
 * @author Erik Pförtner
 */
@DisplayName("schedule conditions written by the agent")
final class ScheduleConditionToolTest {

    /**
     * The module under test.
     */
    private static final ModuleTester NPC = ModuleTester.of(NpcModule.class);

    /**
     * The conditions the seeded run draws from, each with whether a change to it must be written.
     */
    private static final List<Case> CASES = List.of(
            new Case("{\"all\":[]}", true),
            new Case("{\"all\":[{\"term\":\"core.world/weekday\",\"subject\":\"here\","
                    + "\"params\":{\"weekdays\":[\"monday\"]}}]}", true),
            new Case("{\"all\":[{\"term\":\"core.glazz2d/probeunknown\",\"subject\":\"this\"}]}", false),
            new Case("{\"all\":[{\"term\":\"core.world/weekday\",\"subject\":\"here\"}]}", false),
            new Case("{\"any\":[{\"not\":{\"term\":\"core.world/time\",\"subject\":\"here\","
                    + "\"params\":{\"from\":60}}}]}", false),
            new Case("{\"all\":[{\"term\":\"core.world/time\",\"subject\":\"here\","
                    + "\"params\":{\"from\":60,\"to\":120}}]}", true));

    /**
     * Creates the test.
     */
    ScheduleConditionToolTest() {
    }

    /**
     * A condition to write and whether it is one a person could keep.
     *
     * @param json  the condition as JSON text
     * @param valid whether the tool must write it
     */
    private record Case(@NotNull String json, boolean valid) {
    }

    /**
     * Returns a schedule with one plan set under a condition and one plan under another.
     *
     * @param setWhen  the plan set's condition
     * @param planWhen the plan's condition
     * @return the schedule as JSON text
     */
    @NotNull
    private static String schedule(@NotNull final String setWhen, @NotNull final String planWhen) {
        return "{\"planSets\":[{\"id\":\"019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9a\",\"name\":\"Rainy day\",\"when\":"
                + setWhen + ",\"plans\":[{\"id\":\"019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9b\","
                + "\"name\":\"Stay in\",\"when\":"
                + planWhen + ",\"body\":{\"stops\":[]}}],"
                + "\"onNoPlan\":\"STAY_HOME\"}]}";
    }

    /**
     * Returns the services: the World, with no module beside it.
     *
     * @param documents the documents the caller sees
     * @return the services
     */
    @NotNull
    private static Services world(@NotNull final List<ProjectDocument<?>> documents) {
        final ServiceCall call = ServiceCall.of("project", new ServiceCaller("agent", NpcApi.ID),
                ProjectDocuments.of(documents));
        return Services.of(call, List.of(ServiceDefinition.of(WorldApi.WORLD_SERVICE, "1.0",
                opened -> WorldService.of(WorldSettings.EMPTY, Extensions.none()))));
    }

    /**
     * Sets Mira's schedule.
     *
     * @param mira     Mira as stored
     * @param replaces the schedule replaced, as read
     * @param value    the new schedule
     * @return the run
     */
    @NotNull
    private static ToolRunResult<ChangedCharacter> set(@NotNull final ProjectDocument<?> mira,
                                                       @NotNull final Optional<String> replaces,
                                                       @NotNull final String value) {
        return NPC.tool(NpcAgents.CHARACTER_CHANGE).documents(AgentProject.villager(), mira)
                .services(world(List.of(AgentProject.villager(), mira)))
                .call(new ChangeCharacter(MIRA, Optional.empty(), Optional.empty(),
                        List.of(new ChangeCharacter.ValueChange("schedule", replaces, Optional.of(value))),
                        List.of()));
    }

    /**
     * Refuses an unknown test by name, with a pointer to where the tests are listed.
     */
    @Test
    @DisplayName("an unknown test is refused by name and nothing is written")
    void unknown() {
        final ToolRunResult<ChangedCharacter> result = set(AgentProject.mira(), Optional.empty(),
                schedule("{\"all\":[{\"term\":\"core.glazz2d/probeunknown\",\"subject\":\"this\"}]}", "{\"all\":[]}"));
        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).startsWith("Nothing was written")
                .contains("Rainy day", "core.glazz2d/probeunknown", "world__state_read");
        assertThat(result.edits()).isEmpty();
    }

    /**
     * Refuses a test stored without the values it requires, naming the missing value.
     */
    @Test
    @DisplayName("a test without its mandatory values is refused, naming the value, and nothing is written")
    void missingParams() {
        final ToolRunResult<ChangedCharacter> result = set(AgentProject.mira(), Optional.empty(),
                schedule("{\"all\":[]}", "{\"all\":[{\"term\":\"core.world/weekday\",\"subject\":\"here\"}]}"));
        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).contains("Stay in", "weekdays");
        assertThat(result.edits()).isEmpty();
    }

    /**
     * Lets a call change one condition while another one the call does not touch is already broken, so a test of a
     * module that is gone never blocks the agent from fixing the rest.
     *
     * @throws ToolFailure never
     */
    @Test
    @DisplayName("a broken condition the call does not touch does not block a valid change")
    void untouchedBroken() throws ToolFailure {
        final String stored = schedule("{\"all\":[{\"term\":\"core.glazz2d/probeunknown\",\"subject\":\"this\"}]}",
                "{\"all\":[]}");
        final ObjectNode json = (ObjectNode) AgentDocuments.encode(AgentProject.mira().content());
        ((ObjectNode) json.get("values")).set("schedule", AgentDocuments.parse(stored, "schedule"));
        final CharacterContent content = Objects.requireNonNull(AgentDocuments.decode(json, new ArrayList<>()));
        final ProjectDocument<CharacterContent> mira = new ProjectDocument<>(NpcApi.CHARACTER, MIRA, "Mira", content);
        final String fixed = schedule("{\"all\":[{\"term\":\"core.glazz2d/probeunknown\",\"subject\":\"this\"}]}",
                "{\"all\":[{\"term\":\"core.world/weekday\",\"subject\":\"here\","
                        + "\"params\":{\"weekdays\":[\"monday\"]}}]}");
        final ToolRunResult<ChangedCharacter> result = set(mira, Optional.of(stored), fixed);
        assertThat(result.failure()).isNull();
        result.applied().assertStored();
    }

    /**
     * Writes random schedules over random stored ones: a call is written exactly when every condition it adds or
     * changes is valid, and a refused call never changes what is stored.
     */
    @Test
    @DisplayName("seeded: a schedule is written exactly when every condition it adds or changes is valid")
    void seeded() {
        for (long seed = 1; seed <= 60; seed++) {
            final SplittableRandom random = new SplittableRandom(seed);
            final Case set = CASES.get(random.nextInt(CASES.size()));
            final Case plan = CASES.get(random.nextInt(CASES.size()));
            final ToolRunResult<ChangedCharacter> result = set(AgentProject.mira(), Optional.empty(),
                    schedule(set.json(), plan.json()));
            final boolean valid = set.valid() && plan.valid();
            assertThat(result.failed()).as("seed %d: %s / %s", seed, set.json(), plan.json()).isEqualTo(!valid);
            if (valid) {
                result.applied().assertStored();
                assertThat(result.applied().document(NpcApi.CHARACTER, MIRA).values().schedule()).isPresent();
            } else {
                assertThat(result.edits()).as("seed %d", seed).isEmpty();
            }
        }
    }
}
