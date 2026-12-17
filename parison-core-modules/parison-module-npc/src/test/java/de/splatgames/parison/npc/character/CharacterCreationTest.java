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

package de.splatgames.parison.npc.character;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.character.CreateCharacter;
import de.splatgames.parison.npc.api.character.CreatedCharacter;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link CharacterCreation}: a character made in the cast is complete at once, and a refused one creates nothing.
 *
 * @author Erik Pförtner
 */
final class CharacterCreationTest {

    /**
     * The archetype's id.
     */
    private static final String VILLAGER = "0190a1b2-c3d4-7e5f-8a9b-0000000000b1";

    /**
     * The module under test.
     */
    private static final ModuleTester NPC = ModuleTester.of(NpcModule.class);

    /**
     * Makes stored content with a key and nothing else.
     *
     * @param key      the export key
     * @param inherits the archetype, or empty
     * @return the content
     */
    @NotNull
    private static CharacterContent content(@NotNull final String key, @NotNull final Optional<String> inherits) {
        return new CharacterContent(key, List.of(), inherits.map(ArchetypeRef::of), CharacterValues.INHERIT_ALL,
                List.of(), Map.of(), OptionalInt.empty());
    }

    /**
     * Returns the archetype Villager.
     *
     * @return the document
     */
    @NotNull
    private static ProjectDocument<CharacterContent> villager() {
        return new ProjectDocument<>(NpcApi.ARCHETYPE, VILLAGER, "Villager", content("villager", Optional.empty()));
    }

    /**
     * Runs the action.
     *
     * @param input     the input
     * @param documents the documents the person sees
     * @return the run's result
     */
    @NotNull
    @SafeVarargs
    private static ActionRunResult<CreatedCharacter> create(
            @NotNull final CreateCharacter input,
            @NotNull final ProjectDocument<CharacterContent>... documents) {
        return NPC.action(CharacterCreation.CREATE).documents(documents).run(input);
    }

    /**
     * A character made with a name, an archetype and a home has them all, under a key made from the name.
     */
    @Test
    @DisplayName("a character made in the cast carries its name, archetype and home at once")
    void complete() {
        final ActionRunResult<CreatedCharacter> result = create(new CreateCharacter("Mira",
                Optional.empty(), Optional.of(VILLAGER), Optional.of("map-1"), Optional.of("bakery-door"),
                Optional.empty()), villager());

        final CreatedCharacter created = result.requireOutput();
        result.applied().assertStored();
        assertThat(created.key()).isEqualTo("mira");
        assertThat(result.applied().created()).hasSize(1);
        final CharacterContent content = result.applied().document(NpcApi.CHARACTER, created.id());
        assertThat(content.key()).isEqualTo("mira");
        assertThat(content.inherits()).contains(ArchetypeRef.of(VILLAGER));
        final List<Home> homes = content.values().homes().orElseThrow();
        assertThat(homes).hasSize(1);
        assertThat(homes.getFirst().at()).isEqualTo(LocationRef.of("map-1", "bakery-door"));
        assertThat(homes.getFirst().when()).isEqualTo(Condition.ALWAYS);
    }

    /**
     * The request another module's action builds is the one the cast sends: the module answers the shared reference
     * and a named character with a home is made as the cast makes it.
     */
    @Test
    @DisplayName("another module's request makes the same character through the shared reference")
    void shared() {
        final ActionRunResult<CreatedCharacter> result = create(CreateCharacter.named("Tom")
                .livingAt("map-1", "pier-end"));

        assertThat(CharacterCreation.CREATE).isSameAs(CreateCharacter.ACTION);
        final CreatedCharacter created = result.requireOutput();
        final CharacterContent content = result.applied().document(NpcApi.CHARACTER, created.id());
        assertThat(content.key()).isEqualTo("tom");
        assertThat(content.inherits()).isEmpty();
        assertThat(content.values().homes().orElseThrow()).extracting(Home::at)
                .containsExactly(LocationRef.of("map-1", "pier-end"));
    }

    /**
     * A name without Latin letters makes no key of its own, so a module that makes several characters in one call
     * names the key to start from; it is still kept free of the keys the person can see.
     */
    @Test
    @DisplayName("a named key wins over the name and still gets a suffix when taken")
    void keyed() {
        final ActionRunResult<CreatedCharacter> fresh = create(CreateCharacter.named("サンプル：ミラ")
                .keyed("example_mira"));
        final ProjectDocument<CharacterContent> taken = new ProjectDocument<>(NpcApi.CHARACTER,
                "0190a1b2-c3d4-7e5f-8a9b-0000000000b3", "Mira", content("example_mira", Optional.empty()));
        final ActionRunResult<CreatedCharacter> again = create(CreateCharacter.named("サンプル：ミラ")
                .keyed("example_mira"), taken);

        assertThat(fresh.requireOutput().key()).isEqualTo("example_mira");
        assertThat(fresh.applied().document(NpcApi.CHARACTER, fresh.requireOutput().id()).key())
                .isEqualTo("example_mira");
        assertThat(again.requireOutput().key()).isNotEqualTo("example_mira").startsWith("example_mira");
        assertThat(create(CreateCharacter.named("Tom").keyed("  ")).requireOutput().key()).isEqualTo("tom");
    }

    /**
     * A taken key gets a suffix instead of failing the save.
     */
    @Test
    @DisplayName("a second Mira gets a key of her own")
    void freeKey() {
        final ProjectDocument<CharacterContent> mira = new ProjectDocument<>(NpcApi.CHARACTER,
                "0190a1b2-c3d4-7e5f-8a9b-0000000000b2", "Mira", content("mira", Optional.empty()));
        final ActionRunResult<CreatedCharacter> result = create(new CreateCharacter("Mira",
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()), mira);

        assertThat(result.requireOutput().key()).isEqualTo("mira_2");
        result.applied().assertStored();
    }

    /**
     * An archetype is made as an archetype, with no home of its own.
     */
    @Test
    @DisplayName("an archetype can be made the same way")
    void archetype() {
        final ActionRunResult<CreatedCharacter> result = create(new CreateCharacter("Guard",
                Optional.of(true), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));

        final CharacterContent content = result.applied().document(NpcApi.ARCHETYPE, result.requireOutput().id());
        assertThat(content.key()).isEqualTo("guard");
        assertThat(content.values().homes()).isEmpty();
    }

    /**
     * Refusals create nothing and keep the typed name in the message.
     */
    @Test
    @DisplayName("a blank name, a hidden archetype or half a home create nothing")
    void refusals() {
        final ActionRunResult<CreatedCharacter> blank = create(new CreateCharacter("  ",
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
        assertThat(blank.failed()).isTrue();
        assertThat(blank.edits()).isEmpty();

        final ActionRunResult<CreatedCharacter> hidden = create(new CreateCharacter("Tom",
                Optional.empty(), Optional.of(VILLAGER), Optional.empty(), Optional.empty(), Optional.empty()));
        assertThat(hidden.failure()).contains("Tom");
        assertThat(hidden.edits()).isEmpty();

        final ActionRunResult<CreatedCharacter> half = create(new CreateCharacter("Tom",
                Optional.empty(), Optional.empty(), Optional.of("map-1"), Optional.empty(), Optional.empty()),
                villager());
        assertThat(half.failure()).contains("Tom");
        assertThat(half.edits()).isEmpty();
    }
}
