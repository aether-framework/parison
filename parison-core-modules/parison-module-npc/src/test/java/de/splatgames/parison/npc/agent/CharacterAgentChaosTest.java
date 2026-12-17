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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.agent.ChangeCharacter;
import de.splatgames.parison.npc.api.agent.ChangedCharacter;
import de.splatgames.parison.npc.api.agent.NpcAgents;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import de.splatgames.parison.npc.inherit.Slot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Changes characters and archetypes over random inheritance chains through the agent tool, and checks after every
 * change that no other document moved, that no own value was lost, and that the result says what happened.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterAgentChaosTest {

    /**
     * The module under test.
     */
    private static final ModuleTester NPC = ModuleTester.of(NpcModule.class);

    /**
     * The changes per seed.
     */
    private static final int ROUNDS = 40;

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(4, 7, 11, 19, 23, 42, 101, 977, 4242, 31337, 65537);
    }

    /**
     * Runs random changes over a random chain.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("an agent's change never edits another document and never loses an own value")
    void chains(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < ROUNDS; round++) {
            this.round(random, seed + "/" + round);
        }
    }

    /**
     * Builds one random project and makes one random change.
     *
     * @param random the source of chance
     * @param label  the seed and round, for failures
     */
    private void round(@NotNull final Random random, @NotNull final String label) {
        final Map<String, ProjectDocument<CharacterContent>> documents = new LinkedHashMap<>();
        final int archetypes = 1 + random.nextInt(4);
        String parent = null;
        for (int index = 0; index < archetypes; index++) {
            final String id = id(index);
            final Optional<String> inherits = parent == null || random.nextInt(4) == 0 ? Optional.empty()
                    : Optional.of(parent);
            documents.put(id, new ProjectDocument<>(NpcApi.ARCHETYPE, id, "Archetype " + index,
                    AgentProject.content("a" + index, inherits, values(random))));
            parent = id;
        }
        final String character = id(9);
        documents.put(character, new ProjectDocument<>(NpcApi.CHARACTER, character, "Character",
                AgentProject.content("c", Optional.of(id(random.nextInt(archetypes))), values(random))));
        final List<String> ids = new ArrayList<>(documents.keySet());
        final String target = random.nextInt(3) == 0 ? ids.get(random.nextInt(ids.size())) : character;
        final CharacterContent before = documents.get(target).content();
        final Slot slot = random.nextBoolean() ? Slot.ROLE : Slot.WALK_SPEED;
        final Optional<?> own = slot.of(before.values());
        final Optional<String> replaces = own.map(CharacterAgentChaosTest::json);
        final boolean stale = random.nextInt(5) == 0;
        final Optional<String> value = own.isPresent() && random.nextInt(3) == 0 ? Optional.empty()
                : Optional.of(json(fresh(slot, random)));
        final Optional<String> sent = stale ? Optional.of(json(fresh(slot, random))) : replaces;

        final ToolRunResult<ChangedCharacter> result = NPC.tool(NpcAgents.CHARACTER_CHANGE)
                .documents(documents.values().toArray(ProjectDocument<?>[]::new))
                .call(new ChangeCharacter(target, Optional.empty(), Optional.empty(),
                        List.of(new ChangeCharacter.ValueChange(slot.key(), sent, value)), List.of()));

        if (stale) {
            assertThat(result.failed()).as("%s: a stale replaces is refused", label).isTrue();
            assertThat(result.edits()).as("%s: nothing written", label).isEmpty();
            return;
        }
        result.applied().assertStored();
        for (final ProjectDocument<CharacterContent> document : documents.values()) {
            final CharacterContent after = result.applied().document(document.type(), document.id());
            if (!document.id().equals(target)) {
                assertThat(after).as("%s: %s untouched", label, document.id()).isEqualTo(document.content());
                continue;
            }
            for (final Slot other : Slot.values()) {
                if (other != slot) {
                    assertThat(other.of(after.values())).as("%s: own %s kept", label, other)
                            .isEqualTo(other.of(before.values()));
                }
            }
            assertThat(slot.of(after.values()).map(CharacterAgentChaosTest::json)).as("%s: changed", label)
                    .isEqualTo(value);
        }
        final boolean inherited = own.isEmpty() && Inheritance.resolve(target, before, Archetypes.of(
                documents.values().stream().filter(document -> document.type().equals(NpcApi.ARCHETYPE))
                        .collect(Collectors.toMap(ProjectDocument::id, ProjectDocument::content))))
                .valueFrom().containsKey(slot);
        if (inherited) {
            assertThat(result.requireOutput().changes()).as("%s: says it overrides", label).singleElement()
                    .asString().contains("inherited from the archetype", "archetype is unchanged");
        }
    }

    /**
     * Returns random own values for the two slots the test changes.
     *
     * @param random the source of chance
     * @return the values
     */
    @NotNull
    private static CharacterValues values(@NotNull final Random random) {
        CharacterValues values = CharacterValues.INHERIT_ALL;
        if (random.nextBoolean()) {
            values = Slot.ROLE.with(values, Optional.of(fresh(Slot.ROLE, random)));
        }
        if (random.nextBoolean()) {
            values = Slot.WALK_SPEED.with(values, Optional.of(fresh(Slot.WALK_SPEED, random)));
        }
        return values;
    }

    /**
     * Returns a value for a slot that is almost certainly new.
     *
     * @param slot   the slot
     * @param random the source of chance
     * @return the value
     */
    @NotNull
    private static Object fresh(@NotNull final Slot slot, @NotNull final Random random) {
        return slot == Slot.ROLE ? "role" + random.nextInt(1_000_000) : (1 + random.nextInt(1_000_000)) / 8.0;
    }

    /**
     * Writes a value as the JSON text the tool reads and returns.
     *
     * @param value a role or a walk speed
     * @return the JSON text
     */
    @NotNull
    private static String json(@NotNull final Object value) {
        return value instanceof String text ? "\"" + text + "\"" : value.toString();
    }

    /**
     * Returns a document id.
     *
     * @param index the document's number
     * @return the id
     */
    @NotNull
    private static String id(final int index) {
        return "0190a1b2-c3d4-7e5f-8a9b-00000000c00" + index;
    }
}
