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


package de.splatgames.parison.npc.inherit;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.Leaving;
import de.splatgames.parison.module.api.document.write.Released;
import de.splatgames.parison.module.api.document.write.RowCopy;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.extension.CharacterAspect;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Tests that a character has after its archetypes left what it had after inheritance before, whichever of them leave.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TakeoverTest {

    /**
     * The table of every text.
     */
    private static final String TABLE = id(900);

    @Test
    @DisplayName("over random chains, every value stays what it was and nothing that leaves is named any more")
    void everyValueStays() {
        for (long seed = 1; seed <= 300; seed++) {
            final Random random = new Random(seed);
            final Map<String, CharacterContent> archetypes = new LinkedHashMap<>();
            for (int index = 0; index < 6; index++) {
                archetypes.put(id(index), content("kind" + index, random.nextInt(4) == 0 && index > 0 ? null
                        : id(index + 1), random, index));
            }
            final CharacterContent mira = content("mira", id(0), random, 50);
            final Set<String> leaving = new HashSet<>();
            archetypes.keySet().stream().filter(each -> random.nextBoolean()).forEach(leaving::add);

            final Released<CharacterContent> released = Takeover.letGo(mira, view(id(50), leaving, archetypes));

            final Resolution before = Inheritance.resolve(id(50), mira,
                    each -> Optional.ofNullable(archetypes.get(each)));
            // An archetype that stays takes over what it was given as well, as every document that holds one does.
            final List<RowCopy> copies = new ArrayList<>(released.copies());
            final Map<String, CharacterContent> staying = new LinkedHashMap<>();
            archetypes.forEach((each, archetype) -> {
                if (!leaving.contains(each)) {
                    final Released<CharacterContent> rewritten = Takeover.letGo(archetype,
                            view(each, leaving, archetypes));
                    copies.addAll(rewritten.copies());
                    staying.put(each, rewritten.content());
                }
            });
            final Resolution after = Inheritance.resolve(id(50), released.content(),
                    each -> Optional.ofNullable(staying.get(each)));
            assertThat(after.values().role()).as("seed " + seed).isEqualTo(before.values().role());
            assertThat(after.values().walkSpeed()).as("seed " + seed).isEqualTo(before.values().walkSpeed());
            assertThat(after.fields()).as("seed " + seed).isEqualTo(before.fields());
            assertThat(after.values().name().map(name -> source(name, copies))).as("seed " + seed)
                    .isEqualTo(before.values().name().map(StringRef::entry));
            assertThat(released.content().inherits().filter(parent -> leaving.contains(parent.archetype().id())))
                    .as("seed " + seed).isEmpty();
            if (!leaving.contains(id(0))) {
                assertThat(released.content()).as("seed " + seed).isEqualTo(mira);
            }
        }
    }

    @Test
    @DisplayName("archetypes that inherit from each other in a loop are taken over once each, and the loop ends")
    void loopEnds() {
        final Random random = new Random(5);
        final Map<String, CharacterContent> archetypes = Map.of(id(0), content("a", id(1), random, 0), id(1),
                content("b", id(0), random, 1));

        final Released<CharacterContent> released = Takeover.letGo(content("mira", id(0), random, 50),
                view(id(50), archetypes.keySet(), archetypes));

        assertThat(released.content().inherits()).isEmpty();
    }

    @Test
    @DisplayName("a plan that reuses a plan of a leaving document gets its stops, or reuses it where it lives on")
    void plansLiveOn() {
        final Plan stops = new Plan(id(100), "Walk", Condition.ALWAYS, new PlanBody.Stops(List.of()));
        final Plan again = new Plan(id(101), "Walk again", Condition.ALWAYS,
                new PlanBody.Reuse(PlanRef.of(id(0), id(100))));
        final CharacterContent holding = withSchedule(null, stops, again);
        final CharacterContent following = withSchedule(id(2), (Plan[]) null);
        final Map<String, CharacterContent> all = Map.of(id(0), holding, id(1), following, id(2), holding);

        final CharacterContent own = withSchedule(null,
                new Plan(id(102), "Two steps", Condition.ALWAYS, new PlanBody.Reuse(PlanRef.of(id(0), id(101)))),
                new Plan(id(103), "From above", Condition.ALWAYS, new PlanBody.Reuse(PlanRef.of(id(1), id(100)))),
                new Plan(id(104), "Missing", Condition.ALWAYS, new PlanBody.Reuse(PlanRef.of(id(0), id(105)))));
        assertThat(bodies(Takeover.letGo(own, view(id(50), Set.of(id(0), id(1)), all)).content())).containsExactly(
                stops.body(), new PlanBody.Reuse(PlanRef.of(id(2), id(100))),
                new PlanBody.Reuse(PlanRef.of(id(0), id(105))));

        // A schedule taken over whole reuses its own plans, as it did where it came from.
        assertThat(bodies(Takeover.letGo(withSchedule(id(0), (Plan[]) null), view(id(50), Set.of(id(0)), all))
                .content())).containsExactly(stops.body(), new PlanBody.Reuse(PlanRef.of(id(50), id(100))));
    }

    @Test
    @DisplayName("aspects of other modules are taken over, except those that are not inherited and those it has itself")
    void aspects() {
        final PayloadType shop = PayloadType.of(ModuleId.of("acme.quests"), "shop");
        final PayloadType giver = PayloadType.of(ModuleId.of("acme.quests"), "giver");
        final PayloadType secret = PayloadType.of(ModuleId.of("acme.quests"), "secret");
        final CharacterContent elder = new CharacterContent("elder", List.of(), Optional.empty(),
                CharacterValues.INHERIT_ALL, List.of(aspect(shop, "elder"), aspect(giver, "elder"),
                aspect(secret, "elder")), Map.of(), OptionalInt.empty());
        final CharacterContent mira = new CharacterContent("mira", List.of(), Optional.of(ArchetypeRef.of(id(0))),
                CharacterValues.INHERIT_ALL, List.of(aspect(giver, "mira")), Map.of(), OptionalInt.empty());
        final Extensions extensions = Extensions.from(List.of(Contributed.of(NpcApi.ASPECTS,
                ModuleId.of("acme.quests"), CharacterAspect.of(secret, new DataVersion(1), LocalizedText.of("Secret"))
                        .asNotInherited())));

        assertThat(Takeover.letGo(mira, new Archetypes(DocumentRef.of(id(50)), Set.of(id(0)), Map.of(id(0), elder),
                extensions)).content().aspects()).containsExactly(aspect(giver, "mira"), aspect(shop, "elder"));
    }

    /**
     * Makes the data of an aspect.
     *
     * @param type the aspect
     * @param of   whose it is
     * @return the data
     */
    @NotNull
    private static ContributedPayload aspect(@NotNull final PayloadType type, @NotNull final String of) {
        return new ContributedPayload(type, new DataVersion(1), JsonNodeFactory.instance.objectNode().put("of", of));
    }

    /**
     * Returns the bodies of every plan of a content.
     *
     * @param content the content
     * @return the bodies in order
     */
    @NotNull
    private static List<PlanBody> bodies(@NotNull final CharacterContent content) {
        return content.values().schedule().orElseThrow().planSets().stream().flatMap(set -> set.plans().stream())
                .map(Plan::body).toList();
    }

    /**
     * Returns the row a text was copied from.
     *
     * @param text   the text
     * @param copies the copies
     * @return the source row, or the text's own if it is no copy
     */
    @NotNull
    private static String source(@NotNull final StringRef text, @NotNull final List<RowCopy> copies) {
        return copies.stream().filter(copy -> copy.copy().equals(text.entry())).map(RowCopy::row).findFirst()
                .orElse(text.entry());
    }

    /**
     * Makes a content with a schedule and nothing else.
     *
     * @param parent the archetype it inherits from, or {@code null}
     * @param plans  the plans, or {@code null} for no schedule
     * @return the content
     */
    @NotNull
    private static CharacterContent withSchedule(@Nullable final String parent, @Nullable final Plan... plans) {
        final Optional<Schedule> schedule = plans == null ? Optional.empty() : Optional.of(new Schedule(List.of(
                new PlanSet(id(200), "Always", Condition.ALWAYS, Arrays.asList(plans), NoPlanOutcome.ABSENT))));
        return new CharacterContent("someone", List.of(), Optional.ofNullable(parent).map(ArchetypeRef::of),
                Slot.SCHEDULE.with(CharacterValues.INHERIT_ALL, schedule), List.of(), Map.of(),
                OptionalInt.empty());
    }

    /**
     * Makes a content with random values.
     *
     * @param key    the key
     * @param parent the archetype it inherits from, or {@code null}
     * @param random the choices
     * @param number a number that makes its values its own
     * @return the content
     */
    @NotNull
    private static CharacterContent content(@NotNull final String key,
                                            @Nullable final String parent,
                                            @NotNull final Random random,
                                            final int number) {
        CharacterValues values = CharacterValues.INHERIT_ALL;
        if (random.nextInt(3) == 0) {
            values = Slot.ROLE.with(values, Optional.of("role_" + number));
        }
        if (random.nextInt(3) == 0) {
            values = Slot.WALK_SPEED.with(values, Optional.of(1.0 + number));
        }
        if (random.nextInt(3) == 0) {
            values = Slot.NAME.with(values, Optional.of(new StringRef(DocumentRef.of(TABLE), id(400 + number))));
        }
        final Map<String, JsonNode> fields = new LinkedHashMap<>();
        for (int field = 0; field < 3; field++) {
            if (random.nextInt(3) == 0) {
                fields.put("field_" + field, JsonNodeFactory.instance.stringNode("of " + number));
            }
        }
        return new CharacterContent(key, List.of(), Optional.ofNullable(parent).map(ArchetypeRef::of), values,
                new ArrayList<>(), fields, OptionalInt.empty());
    }

    /**
     * Makes a stable id.
     *
     * @param number the number it stands for
     * @return the id
     */
    @NotNull
    private static String id(final int number) {
        return "019a4f6e-8b2c-7d31-9f0e-" + String.format(Locale.ROOT, "%012d", number);
    }

    /**
     * Makes a view of leaving archetypes.
     *
     * @param self    the document whose rule runs
     * @param leaving the ids of the archetypes that leave
     * @param all     every archetype
     * @return the view
     */
    @NotNull
    private static Leaving view(@NotNull final String self,
                                @NotNull final Set<String> leaving,
                                @NotNull final Map<String, CharacterContent> all) {
        return new Archetypes(DocumentRef.of(self), leaving, all, Extensions.none());
    }

    /**
     * A view of leaving archetypes.
     *
     * @param self       the document whose rule runs
     * @param leaving    the ids of the archetypes that leave
     * @param all        every archetype
     * @param extensions what other modules contribute
     */
    private record Archetypes(@NotNull DocumentRef self,
                              @NotNull Set<String> leaving,
                              @NotNull Map<String, CharacterContent> all,
                              @NotNull Extensions extensions) implements Leaving {

        /**
         * {@inheritDoc}
         *
         * @param documentId the document
         * @return {@code true} if it leaves
         */
        @Override
        public boolean leaves(@NotNull final String documentId) {
            return this.leaving.contains(documentId);
        }

        /**
         * {@inheritDoc}
         *
         * @param type       the type
         * @param documentId the document
         * @param <C>        the content's type
         * @return the content, if it leaves
         */
        @Override
        public <C> @NotNull Optional<C> find(@NotNull final DocumentType<C> type,
                                             @NotNull final String documentId) {
            return this.leaving.contains(documentId) && type.equals(NpcApi.ARCHETYPE)
                    ? Optional.of(type.valueType().cast(this.all.get(documentId))) : Optional.empty();
        }
    }
}
