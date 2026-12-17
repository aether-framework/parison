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

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.Characters;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.export.ExportedCharacter;
import de.splatgames.parison.npc.api.export.ExportedPlan;
import de.splatgames.parison.npc.api.export.ExportedPlanSet;
import de.splatgames.parison.npc.api.export.ExportedRef;
import de.splatgames.parison.npc.api.export.ExportedRelation;
import de.splatgames.parison.npc.api.export.ExportedStop;
import de.splatgames.parison.npc.api.extension.CharacterAspect;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.format.CharacterExport;
import de.splatgames.parison.npc.service.CharacterService;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Holds the character export view to one source of truth: over generated projects, every value the view carries is
 * the value the character service resolves for the same character, and no other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportedValuesTest {

    /**
     * The data of the random aspect.
     *
     * @param quest the quest's id
     */
    record Giver(@NotNull String quest) {
    }

    /**
     * The codec of the random aspect's data.
     */
    private static final Codec<Giver> GIVER = RecordCodecs.derive(MethodHandles.lookup(), Giver.class);


    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 1, 2, 3, 5, 8, 13, 21, 34, 55, 89);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the view's values are exactly the values the character service resolves")
    void sameAsService(final long seed) {
        final Random random = new Random(seed);
        final List<ProjectDocument<?>> documents = randomProject(random);
        final ProjectDocuments project = ProjectDocuments.of(documents);
        final Characters service = CharacterService.open(ServiceCall.of("p", new ServiceCaller("t", NpcApi.ID),
                project));
        final FormatContext context = FormatContext.of(Extensions.none(), project);

        for (final ProjectDocument<CharacterContent> document : project.documents(NpcApi.CHARACTER)) {
            final CharacterValues resolved = service.resolved(new CharacterRef(DocumentRef.of(document.id())))
                    .orElseThrow();
            final ExportedCharacter view = CharacterExport.map(document, context);
            final String when = "seed " + seed + " " + document.name();

            assertThat(view.key()).as(when).isEqualTo(document.content().key());
            assertThat(view.name().map(text -> text.table() + "/" + text.entry())).as(when + " name")
                    .isEqualTo(resolved.name().map(ref -> ref.table().id() + "/" + ref.entry()));
            assertThat(view.description().map(text -> text.table() + "/" + text.entry())).as(when + " description")
                    .isEqualTo(resolved.description().map(ref -> ref.table().id() + "/" + ref.entry()));
            assertThat(view.role()).as(when + " role").isEqualTo(resolved.role());
            assertThat(view.homes()).as(when + " homes").isEqualTo(resolved.homes().orElse(List.of()));
            assertThat(view.appearance()).as(when + " appearance").isEqualTo(resolved.appearance());
            assertThat(view.social()).as(when + " social").isEqualTo(resolved.social());
            assertThat(view.walkSpeed()).as(when + " walk speed").isEqualTo(resolved.walkSpeed());
            final Map<String, Object> portraits = new LinkedHashMap<>();
            view.portraits().forEach(portrait -> portraits.put(portrait.expression().id(), portrait.image()));
            assertThat(portraits).as(when + " portraits").isEqualTo(resolved.portraits().orElse(Map.of()));
            assertThat(planShape(view.schedule())).as(when + " schedule")
                    .isEqualTo(planShape(resolved.schedule().orElse(Schedule.EMPTY)));
            assertThat(view.relations().stream().filter(ExportedRelation::stated)
                    .map(relation -> relation.relation() + ">" + relation.other().id() + ":" + relation.kind()))
                    .as(when + " stated relations").containsExactlyElementsOf(resolved.relations().orElse(List.of())
                            .stream().map(relation -> relation.id() + ">" + relation.other().character().id() + ":"
                                    + relation.kind()).toList());
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a character's aspect read through the service is the one the export resolves, inheritable or not")
    void aspectsSameAsExport(final long seed) {
        final Random random = new Random(seed);
        final ProjectDocuments project = ProjectDocuments.of(randomProject(random));
        final PayloadType giver = PayloadType.of(ModuleId.of("acme.quests"), "giver");
        final Extensions notInherited = Extensions.from(List.of(Contributed.of(NpcApi.ASPECTS,
                ModuleId.of("acme.quests"), CharacterAspect.of(giver, new DataVersion(2), LocalizedText.of("Giver"))
                        .asNotInherited())));
        final Extensions inherited = Extensions.from(List.of(Contributed.of(NpcApi.ASPECTS, ModuleId.of("acme.quests"),
                CharacterAspect.of(giver, new DataVersion(2), LocalizedText.of("Giver")))));
        final Characters absent = CharacterService.open(ServiceCall.of("p", new ServiceCaller("t", NpcApi.ID), project,
                Extensions.none()));
        for (final Extensions extensions : List.of(inherited, notInherited)) {
            final Characters service = CharacterService.open(ServiceCall.of("p", new ServiceCaller("t", NpcApi.ID),
                    project, extensions));
            final FormatContext context = FormatContext.of(extensions, project);
            for (final ProjectDocument<CharacterContent> document : project.documents(NpcApi.CHARACTER)) {
                final CharacterRef character = new CharacterRef(DocumentRef.of(document.id()));
                final String when = "seed " + seed + " " + document.name() + " " + extensions.of(NpcApi.ASPECTS);
                final Optional<ContributedPayload> exported = ContributedPayload.find(
                        CharacterExport.map(document, context).aspects(), giver);
                assertThat(service.aspect(character, giver)).as(when).isEqualTo(exported);
                if (extensions.equals(inherited)) {
                    assertThat(absent.aspect(character, giver)).as(when + ": the module absent, its data still read")
                            .isEqualTo(exported);
                }
                if (extensions.equals(notInherited)) {
                    assertThat(service.aspect(character, giver)).as(when + ": never from an archetype")
                            .isEqualTo(ContributedPayload.find(document.content().aspects(), giver));
                }
                assertThat(service.aspect(character, giver, new DataVersion(2), GIVER).map(Giver::quest))
                        .as(when + " typed").isEqualTo(exported.map(payload -> payload.data().get("quest")
                                .asString()));
                assertThat(service.aspect(character, giver, new DataVersion(3), GIVER))
                        .as(when + " another version is not read").isEmpty();
            }
        }
        assertThat(CharacterService.open(ServiceCall.of("p", new ServiceCaller("t", NpcApi.ID), project))
                .aspect(new CharacterRef(DocumentRef.of("missing")), giver)).isEmpty();
    }

    /**
     * Returns a project of random characters and archetypes, some inheriting from each other, some from
     * archetypes that are gone.
     *
     * @param random the source of chance
     * @return the documents
     */
    @NotNull
    private static List<ProjectDocument<?>> randomProject(@NotNull final Random random) {
        final RandomCharacters generator = new RandomCharacters(random.nextLong());
        final List<ProjectDocument<?>> documents = new ArrayList<>();
        final List<String> archetypes = generator.archetypes;
        for (int index = 0; index < archetypes.size(); index++) {
            final CharacterContent content = generator.character("arch" + index);
            documents.add(new ProjectDocument<>(NpcApi.ARCHETYPE, archetypes.get(index), "Archetype " + index,
                    content));
        }
        final List<String> characters = generator.characters;
        for (int index = 0; index < characters.size(); index++) {
            documents.add(new ProjectDocument<>(NpcApi.CHARACTER, characters.get(index), "Character " + index,
                    generator.character("c" + index)));
        }
        if (random.nextBoolean()) {
            documents.add(new ProjectDocument<>(NpcApi.CAST, generator.cast, "Cast",
                    new CastContent(List.of(), List.of(), List.of(), CastContent.STARTING_RELATION_TYPES,
                            FieldSchema.of(), random.nextBoolean(), random.nextBoolean())));
        }
        return documents;
    }

    /**
     * Writes down the plan sets of a view: ids, plans and their own stops.
     *
     * @param sets the view's plan sets
     * @return the shape
     */
    @NotNull
    private static List<String> planShape(@NotNull final List<ExportedPlanSet> sets) {
        final List<String> shape = new ArrayList<>();
        for (final ExportedPlanSet set : sets) {
            shape.add("set " + set.id() + " " + set.name() + " " + set.when() + " " + set.onNoPlan());
            for (final ExportedPlan plan : set.plans()) {
                shape.add("plan " + plan.id() + " " + plan.name() + " " + plan.when());
                if (plan.reused().isEmpty()) {
                    for (final ExportedStop stop : plan.stops()) {
                        shape.add("stop " + stop.id() + " " + stop.at() + " " + stop.time() + " " + stop.facing()
                                + " " + stop.activity().map(ExportedRef::id));
                    }
                }
            }
        }
        return shape;
    }

    /**
     * Writes down the plan sets of a resolved schedule the way {@link #planShape(List)} writes a view's.
     *
     * @param schedule the schedule
     * @return the shape
     */
    @NotNull
    private static List<String> planShape(@NotNull final Schedule schedule) {
        final List<String> shape = new ArrayList<>();
        for (final PlanSet set : schedule.planSets()) {
            shape.add("set " + set.id() + " " + set.name() + " " + set.when() + " " + set.onNoPlan());
            for (final Plan plan : set.plans()) {
                shape.add("plan " + plan.id() + " " + plan.name() + " " + plan.when());
                if (plan.body() instanceof PlanBody.Stops(final List<Stop> stops)) {
                    stops.forEach(stop -> shape.add("stop " + stop.id() + " " + stop.at() + " " + stop.time() + " "
                            + stop.facing() + " " + stop.activity().map(ActivityRef::activity)));
                }
            }
        }
        return shape;
    }
}
