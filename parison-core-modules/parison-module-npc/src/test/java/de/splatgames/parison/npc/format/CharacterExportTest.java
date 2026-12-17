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

package de.splatgames.parison.npc.format;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.export.ExportedCharacter;
import de.splatgames.parison.npc.api.export.ExportedRef;
import de.splatgames.parison.npc.api.export.ExportedRelation;
import de.splatgames.parison.npc.api.export.ExportedStop;
import de.splatgames.parison.npc.api.extension.CharacterAspect;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.translation.api.StringStatus;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Holds the character export view to the project: its values are the values the character service resolves, its
 * references carry ids and keys, and the cast decides which team fields leave the project.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterExportTest {

    /**
     * Builds JSON values.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The text every test of the fixed project types.
     */
    private static final String TEXT = "Mira's text";

    /**
     * Returns the seeds of the seeded tests.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 1, 2, 3, 5, 8, 13, 21, 34, 55, 89);
    }

    @Test
    @DisplayName("a character's view names its ids, keys, texts, look, schedule, relations, aspects and credits")
    void mira() {
        final ExportedCharacter view = view(ExportProject.MIRA);

        assertThat(view.id()).isEqualTo(ExportProject.MIRA);
        assertThat(view.key()).isEqualTo("mira");
        assertThat(view.formerKeys()).containsExactly("mira_old");
        assertThat(view.documentName()).isEqualTo(TEXT);
        assertThat(view.archetype()).contains(new ExportedRef(ExportProject.VILLAGER, Optional.of("villager"),
                Optional.of("Villager " + TEXT)));
        assertThat(view.name()).hasValueSatisfying(name -> {
            assertThat(name.table()).isEqualTo(ExportProject.TABLE);
            assertThat(name.entry()).isEqualTo(ExportProject.ENTRY);
            assertThat(name.key()).contains("npc.mira.name");
            assertThat(name.sourceLocale()).contains("en");
            assertThat(name.texts()).containsExactly(Map.entry("en", TEXT));
            assertThat(name.status()).containsEntry("de", StringStatus.MISSING);
        });
        assertThat(view.description()).isEmpty();
        assertThat(view.role()).contains("merchant");
        assertThat(view.roleName()).contains(TEXT);
        assertThat(view.walkSpeed()).as("inherited from the archetype").contains(1.5);
        assertThat(view.homes()).extracting(home -> home.id()).containsExactly(ExportProject.HOME);
        assertThat(view.portraits()).singleElement().satisfies(portrait -> {
            assertThat(portrait.expression()).isEqualTo(new ExportedRef(ExportProject.HAPPY, Optional.of("happy"),
                    Optional.of(TEXT)));
            assertThat(portrait.image()).isEqualTo(ExportProject.PORTRAIT);
        });
        final ExportedStop stop = view.schedule().getFirst().plans().getFirst().stops().getFirst();
        assertThat(stop.id()).isEqualTo(ExportProject.STOP);
        assertThat(stop.activity()).contains(new ExportedRef(ExportProject.SELL, Optional.of("sell"),
                Optional.of(TEXT)));
        assertThat(view.relations()).containsExactly(new ExportedRelation(new ExportedRef(ExportProject.TOM,
                Optional.of("tom"), Optional.of("Tom")), "friend", Optional.of("Friend"),
                ExportProject.RELATION, true, TEXT));
        assertThat(view.aspects()).extracting(aspect -> aspect.type()).containsExactly(ExportProject.PRESENT);
        assertThat(view.credits()).singleElement().satisfies(credit -> {
            assertThat(credit.rig().id()).isEqualTo(ExportProject.RIG);
            assertThat(credit.part()).isEqualTo(ExportProject.PART);
            assertThat(credit.license()).contains("CC-BY " + TEXT);
            assertThat(credit.credits()).contains("by " + TEXT);
        });
        assertThat(view.sheet().present()).isTrue();
        assertThat(view.sheet().bake()).hasValueSatisfying(baked -> assertThat(baked.image().getWidth())
                .isPositive());
        assertThat(view.sheet().bake()).as("baked once").isSameAs(view.sheet().bake());
    }

    @Test
    @DisplayName("a relation another character states shows on the other side, with the stating character's key")
    void otherSide() {
        final ExportedCharacter view = view(ExportProject.TOM);

        assertThat(view.relations()).containsExactly(new ExportedRelation(new ExportedRef(ExportProject.MIRA,
                Optional.of("mira"), Optional.of(TEXT)), "friend", Optional.of("Friend"),
                ExportProject.RELATION, false, TEXT));
        assertThat(view.archetype()).isEmpty();
        assertThat(view.sheet().present()).isFalse();
        assertThat(view.sheet().bake()).isEmpty();
    }

    @Test
    @DisplayName("an aspect its module declares not inheritable reaches a character only from the character itself")
    void notInheritedAspect() {
        final PayloadType shop = PayloadType.of(ModuleId.of("acme.shop"), "stock");
        final PayloadType gone = PayloadType.of(ModuleId.of("gone.mod"), "mood");
        final CharacterContent villager = new CharacterContent("villager", List.of(), Optional.empty(),
                CharacterValues.INHERIT_ALL,
                List.of(new ContributedPayload(ExportProject.PRESENT, new DataVersion(1), NODES.objectNode()),
                        new ContributedPayload(shop, new DataVersion(1), NODES.objectNode().put("from", "villager")),
                        new ContributedPayload(gone, new DataVersion(2), NODES.objectNode())),
                Map.of(), OptionalInt.empty());
        final CharacterContent tom = new CharacterContent("tom", List.of(), Optional.of(new ArchetypeRef(
                DocumentRef.of(ExportProject.VILLAGER))), CharacterValues.INHERIT_ALL, List.of(), Map.of(),
                OptionalInt.empty());
        final CharacterContent ana = new CharacterContent("ana", List.of(), Optional.of(new ArchetypeRef(
                DocumentRef.of(ExportProject.VILLAGER))), CharacterValues.INHERIT_ALL,
                List.of(new ContributedPayload(shop, new DataVersion(1), NODES.objectNode().put("from", "ana"))),
                Map.of(), OptionalInt.empty());
        final ProjectDocument<CharacterContent> tomDocument = new ProjectDocument<>(NpcApi.CHARACTER,
                ExportProject.TOM, "Tom", tom);
        final ProjectDocument<CharacterContent> anaDocument = new ProjectDocument<>(NpcApi.CHARACTER,
                "0190a1b2-c3d4-7e5f-8a9b-0000000000a1", "Ana", ana);
        final ProjectDocuments project = ProjectDocuments.of(List.of(tomDocument, anaDocument,
                new ProjectDocument<>(NpcApi.ARCHETYPE, ExportProject.VILLAGER, "Villager", villager),
                new ProjectDocument<>(NpcApi.CAST, ExportProject.CAST, "Cast", ExportProject.cast(TEXT))));
        final Extensions extensions = Extensions.from(List.of(
                Contributed.of(NpcApi.ASPECTS, ModuleId.of("acme.quests"),
                        CharacterAspect.of(ExportProject.PRESENT, LocalizedText.of("Quest giver"))),
                Contributed.of(NpcApi.ASPECTS, ModuleId.of("acme.shop"),
                        CharacterAspect.of(shop, LocalizedText.of("Stock")).asNotInherited())));
        final FormatContext context = FormatContext.of(extensions, project);

        final ExportedCharacter tomView = CharacterExport.map(tomDocument, context);
        final ExportedCharacter anaView = CharacterExport.map(anaDocument, context);

        assertThat(tomView.aspects()).as("the stock stays with the villager").extracting(ContributedPayload::type)
                .containsExactly(ExportProject.PRESENT);
        assertThat(anaView.aspects()).as("Ana's own stock is hers").extracting(ContributedPayload::type)
                .containsExactly(shop, ExportProject.PRESENT);
        assertThat(anaView.aspects().getFirst().data().get("from").stringValue()).isEqualTo("ana");
        assertThat(CharacterExport.inheritable(context).test(gone.id()))
                .as("a type of an absent module is inherited, its data never dropped").isTrue();
    }

    @Test
    @DisplayName("without the translation module a text still names its table and entry, with no texts")
    void noTranslation() {
        final List<ProjectDocument<?>> documents = ExportProject.documents(TEXT);
        final FormatContext context = FormatContext.of(Extensions.none(), ProjectDocuments.of(documents));

        final ExportedCharacter view = CharacterExport.map(mira(documents), context);

        assertThat(view.name()).hasValueSatisfying(name -> {
            assertThat(name.entry()).isEqualTo(ExportProject.ENTRY);
            assertThat(name.key()).isEmpty();
            assertThat(name.texts()).isEmpty();
        });
        assertThat(view.aspects()).as("no module contributes aspects").isEmpty();
    }

    @Test
    @DisplayName("a switched-off relations or social section leaves the view, as it leaves the service")
    void switchedOff() {
        final List<ProjectDocument<?>> documents = new ArrayList<>(ExportProject.documents(TEXT));
        documents.removeIf(document -> document.type().equals(NpcApi.CAST));
        final CastContent cast = ExportProject.cast(TEXT);
        documents.add(new ProjectDocument<>(NpcApi.CAST, ExportProject.CAST, "Cast", new CastContent(cast.roles(),
                cast.activities(), cast.expressions(), cast.relationTypes(), cast.fields(), false, false)));

        final ExportedCharacter mira = CharacterExport.map(mira(documents), ExportProject.context(TEXT, documents));

        assertThat(mira.relations()).isEmpty();
        assertThat(mira.social()).isEmpty();
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("exactly the team fields the cast marks as included in exports leave the project, inherited or own")
    void fieldsNeverLeak(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 20; round++) {
            final List<Field> schema = new ArrayList<>();
            final Set<String> included = new LinkedHashSet<>();
            for (int index = 0; index < 6; index++) {
                final Field field = Field.of("f" + index, LocalizedText.of("Field " + index), FieldType.TEXT);
                if (random.nextBoolean()) {
                    schema.add(field);
                    included.add(field.id());
                } else {
                    schema.add(field.asNotExported());
                }
            }
            final Map<String, JsonNode> own = randomFields(random);
            final Map<String, JsonNode> inherited = randomFields(random);
            final List<ProjectDocument<?>> documents = List.of(
                    new ProjectDocument<>(NpcApi.CAST, "cast", "Cast", new CastContent(List.of(), List.of(),
                            List.of(), CastContent.STARTING_RELATION_TYPES,
                            FieldSchema.of(schema.toArray(Field[]::new)), true, true)),
                    new ProjectDocument<>(NpcApi.ARCHETYPE, "a", "A", new CharacterContent("a", List.of(),
                            Optional.empty(), CharacterValues.INHERIT_ALL, List.of(), inherited,
                            OptionalInt.empty())),
                    new ProjectDocument<>(NpcApi.CHARACTER, "c", "C", new CharacterContent("c", List.of(),
                            Optional.of(new ArchetypeRef(DocumentRef.of("a"))), CharacterValues.INHERIT_ALL,
                            List.of(), own, OptionalInt.empty())));
            final ProjectDocuments project = ProjectDocuments.of(documents);

            final ExportedCharacter view = CharacterExport.map(project.documents(NpcApi.CHARACTER).getFirst(),
                    FormatContext.of(Extensions.none(), project));

            final Set<String> held = new LinkedHashSet<>(own.keySet());
            held.addAll(inherited.keySet());
            held.retainAll(included);
            final String when = "seed " + seed + " round " + round;
            assertThat(view.fields().keySet()).as(when).containsExactlyInAnyOrderElementsOf(held);
            for (final String id : held) {
                assertThat(view.fields().get(id)).as(when + " " + id)
                        .isEqualTo(own.containsKey(id) ? own.get(id) : inherited.get(id));
            }
        }
    }

    /**
     * Finds Mira among the documents.
     *
     * @param documents the documents
     * @return Mira's document
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static ProjectDocument<CharacterContent> mira(@NotNull final List<ProjectDocument<?>> documents) {
        return (ProjectDocument<CharacterContent>) documents.stream()
                .filter(document -> document.id().equals(ExportProject.MIRA)).findFirst().orElseThrow();
    }

    /**
     * Maps one character of the fixed project.
     *
     * @param id the character's id
     * @return its view
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static ExportedCharacter view(@NotNull final String id) {
        final List<ProjectDocument<?>> documents = ExportProject.documents(TEXT);
        final ProjectDocument<CharacterContent> document = (ProjectDocument<CharacterContent>) documents.stream()
                .filter(each -> each.id().equals(id)).findFirst().orElseThrow();
        return CharacterExport.map(document, ExportProject.context(TEXT, documents));
    }

    /**
     * Returns random fields, some of them unknown to every cast.
     *
     * @param random the source of chance
     * @return the fields
     */
    @NotNull
    private static Map<String, JsonNode> randomFields(@NotNull final Random random) {
        final Map<String, JsonNode> fields = new LinkedHashMap<>();
        for (int index = 0; index < 8; index++) {
            if (random.nextBoolean()) {
                fields.put("f" + index, NODES.stringNode("value " + random.nextInt(100)));
            }
        }
        return fields;
    }
}
