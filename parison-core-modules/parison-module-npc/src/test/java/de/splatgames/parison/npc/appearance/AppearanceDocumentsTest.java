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


package de.splatgames.parison.npc.appearance;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.PartChoice;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.expression.Expression;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.reference.PartRef;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.rig.Animation;
import de.splatgames.parison.npc.api.rig.BodyType;
import de.splatgames.parison.npc.api.rig.Foot;
import de.splatgames.parison.npc.api.rig.Part;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.npc.api.rig.Rule;
import de.splatgames.parison.world.api.condition.Condition;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the rig document's declaration and stored form, and the checks of rigs, looks and portraits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Rig documents and appearance checks")
final class AppearanceDocumentsTest {

    /**
     * The module's definition.
     */
    private static final ModuleDefinition DEFINITION = ModuleTester.of(NpcModule.class).definition();

    /**
     * The rig's document id.
     */
    private static final String RIG_ID = "01900000-0000-7000-8000-0000000000aa";

    /**
     * The stored rig of the fixture: bodies slim and broad, slots base (required), feet, hair and hat.
     */
    private static final RigContent TOWN = read("/golden/rig-v1.json");

    /**
     * The rig's document.
     */
    private static final ProjectDocument<RigContent> RIG = new ProjectDocument<>(NpcApi.RIG, RIG_ID, "Town", TOWN);

    @Test
    @DisplayName("the rig is declared with its codec, data version 1, a fresh rig and its check")
    void rigDeclared() {
        final DocumentDefinition<RigContent> definition = DEFINITION.document(NpcApi.RIG).orElseThrow();
        assertThat(definition.codec()).isSameAs(RigContent.CODEC);
        assertThat(definition.currentVersion()).isEqualTo(RigData.CURRENT);
        assertThat(definition.newContent()).isEqualTo(RigDocuments.fresh());
        assertThat(definition.checks()).extracting(check -> check.getClass().getSimpleName())
                .containsExactly("RigCheck");
        assertThat(DEFINITION.referenceKinds()).contains(NpcApi.RIG_KIND, NpcApi.PART_KIND);
        assertThat(check(new RigCheck(), new ProjectDocument<>(NpcApi.RIG, RIG_ID, "New", RigDocuments.fresh()),
                List.of())).isEmpty();
    }

    @Test
    @DisplayName("a stored rig reads back and writes the same JSON")
    void rigGolden() throws IOException {
        final JsonNode stored = json("/golden/rig-v1.json");
        assertThat(RigContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, TOWN).result().orElseThrow())
                .isEqualTo(stored);
    }

    @Test
    @DisplayName("a rig that names only what it has has no problems")
    void cleanRig() {
        assertThat(check(new RigCheck(), RIG, List.of())).isEmpty();
    }

    @Test
    @DisplayName("each name a rig does not have is reported, and a foot outside the frame")
    void brokenRig() {
        final Part hat = TOWN.part(id(6)).orElseThrow();
        final RigContent broken = new RigContent(TOWN.frameWidth(), TOWN.frameHeight(), TOWN.columns(),
                new Foot(10, 30, 7, 2), TOWN.directions(),
                List.of(new Animation("spin", "Spin", 0, 1, List.of(100), List.of("north"), true)),
                List.of(new BodyType("slim", "Slim", List.of("tail"))), TOWN.slots(),
                List.of(new Part(hat.id(), "hat", "Hat", hat.sheet(), List.of("tall"), List.of("fur"),
                        Optional.empty(), Optional.empty())),
                List.of(new Rule(id(20), "Odd", "wings", List.of(id(30)), List.of("tail"), Map.of(id(31), hat.id()))),
                List.of());
        final List<Problem> problems = check(new RigCheck(),
                new ProjectDocument<>(NpcApi.RIG, RIG_ID, "Broken", broken), List.of());
        assertThat(problems).extracting(Problem::code).containsExactlyInAnyOrder(RigCheck.FOOT_OUTSIDE,
                RigCheck.UNKNOWN, RigCheck.UNKNOWN, RigCheck.UNKNOWN, RigCheck.UNKNOWN, RigCheck.UNKNOWN,
                RigCheck.UNKNOWN, RigCheck.UNKNOWN, RigCheck.UNKNOWN);
    }

    @Test
    @DisplayName("a look dressed from what its rig offers has no problems")
    void cleanLook() {
        final Look look = layered("broad", Map.of("base", part(2), "hair", part(4)),
                Map.of("skin", "pale", "hair", "red"));
        assertThat(check(new AppearanceCheck(), character(look, List.of()), List.of(RIG))).isEmpty();
    }

    @Test
    @DisplayName("an unknown body, palette or ramp, an unfit part and an empty required slot are reported")
    void brokenLook() {
        final Look look = layered("tall", Map.of("hair", part(6), "feet", part(9), "hat", part(7)),
                Map.of("skin", "green", "fur", "red"));
        assertThat(check(new AppearanceCheck(), character(look, List.of()), List.of(RIG)))
                .extracting(Problem::code).containsExactlyInAnyOrder(AppearanceCheck.UNKNOWN,
                        AppearanceCheck.UNKNOWN, AppearanceCheck.UNKNOWN, AppearanceCheck.PART_UNFIT,
                        AppearanceCheck.PART_UNFIT, AppearanceCheck.SLOT_EMPTY);
        final Look broad = layered("slim", Map.of("base", part(2)), Map.of());
        assertThat(check(new AppearanceCheck(), character(broad, List.of()), List.of(RIG)))
                .extracting(Problem::message).containsExactly("The part 'Broad body' does not fit the body 'slim'");
        final Look other = new Look.Layered(new RigRef(new DocumentRef(RIG_ID)), "slim",
                Map.of("base", new PartChoice(new PartRef(new DocumentRef(id(99)), id(1)))), false);
        assertThat(check(new AppearanceCheck(), character(other, List.of()), List.of(RIG)))
                .extracting(Problem::code).containsExactly(AppearanceCheck.PART_UNFIT);
    }

    @Test
    @DisplayName("a look on a rig that does not exist is reported once")
    void missingRig() {
        final Look look = new Look.Sheet(new RigRef(new DocumentRef(id(99))), AssetRef.of(new UUID(1, 2)));
        assertThat(check(new AppearanceCheck(), character(look, List.of()), List.of(RIG)))
                .extracting(Problem::code).containsExactly(AppearanceCheck.RIG_MISSING);
    }

    @Test
    @DisplayName("a variant that changes slots keeps the base's required parts; one that replaces the look does not")
    void variants() {
        final Look base = layered("slim", Map.of("base", part(1)), Map.of());
        final Variant hat = new Variant(id(40), "Hat", Condition.ALWAYS, 0, 1,
                layered("slim", Map.of("hat", part(6)), Map.of()));
        final Variant locked = new Variant(id(41), "Locked", Condition.ALWAYS, 0, 1,
                layered("slim", Map.of("hat", part(6)), Map.of()));
        final Look lockedBase = new Look.Layered(new RigRef(new DocumentRef(RIG_ID)), "slim",
                Map.of("base", part(1)), true);
        final Variant sheet = new Variant(id(42), "Sheet", Condition.ALWAYS, 0, 1,
                new Look.Sheet(new RigRef(new DocumentRef(RIG_ID)), AssetRef.of(new UUID(3, 4))));
        assertThat(check(new AppearanceCheck(), character(base, List.of(hat, sheet)), List.of(RIG))).isEmpty();
        assertThat(check(new AppearanceCheck(), character(lockedBase, List.of(locked)), List.of(RIG))).isEmpty();
        final Variant bare = new Variant(id(43), "Bare", Condition.ALWAYS, 0, 1,
                new Look.Layered(new RigRef(new DocumentRef(RIG_ID)), "slim", Map.of("hat", part(6)), false));
        final Look sheetBase = new Look.Sheet(new RigRef(new DocumentRef(RIG_ID)), AssetRef.of(new UUID(5, 6)));
        assertThat(check(new AppearanceCheck(), character(sheetBase, List.of(bare)), List.of(RIG)))
                .extracting(Problem::code).containsExactly(AppearanceCheck.SLOT_EMPTY);
    }

    @Test
    @DisplayName("every expression of the cast needs a portrait once a character has portraits, own or inherited")
    void portraits() {
        final CastContent cast = new CastContent(List.of(), List.of(),
                List.of(new Expression(id(50), "smile", "Smile"), new Expression(id(51), "frown", "Frown")));
        final ProjectDocument<CastContent> castDocument = new ProjectDocument<>(NpcApi.CAST, id(60), "Cast", cast);
        final AssetRef image = AssetRef.of(new UUID(7, 8));
        final ProjectDocument<CharacterContent> none = character(Optional.empty(), Optional.empty());
        assertThat(check(new PortraitCheck(), none, List.of(castDocument))).isEmpty();
        final ProjectDocument<CharacterContent> one = character(Optional.empty(), Optional.of(Map.of(id(50), image)));
        assertThat(check(new PortraitCheck(), one, List.of(castDocument))).extracting(Problem::message)
                .containsExactly("No portrait is drawn for the expression 'Frown'");
        assertThat(check(new PortraitCheck(), one, List.of())).isEmpty();
        final ProjectDocument<CharacterContent> archetype = new ProjectDocument<>(NpcApi.ARCHETYPE, id(61),
                "Villager", content(Optional.empty(), Optional.empty(),
                        Optional.of(Map.of(id(50), image, id(51), image))));
        final ProjectDocument<CharacterContent> heir = new ProjectDocument<>(NpcApi.CHARACTER, id(62), "Heir",
                content(Optional.of(new ArchetypeRef(new DocumentRef(id(61)))), Optional.empty(), Optional.empty()));
        assertThat(check(new PortraitCheck(), heir, List.of(castDocument, archetype))).isEmpty();
        assertThat(check(new PortraitCheck(), heir, List.of(castDocument))).isEmpty();
    }

    /**
     * Returns a fixture id.
     *
     * @param number the number at its end
     * @return the id
     */
    @NotNull
    private static String id(final int number) {
        return "01900000-0000-7000-8000-%012x".formatted(number);
    }

    /**
     * Returns the choice of a rig part.
     *
     * @param number the part's fixture number
     * @return the choice
     */
    @NotNull
    private static PartChoice part(final int number) {
        return new PartChoice(new PartRef(new DocumentRef(RIG_ID), id(number)));
    }

    /**
     * Returns an open dressed look on the fixture rig.
     *
     * @param body     the body
     * @param parts    the parts by slot
     * @param recolors the ramps by palette
     * @return the look
     */
    @NotNull
    private static Look layered(@NotNull final String body, @NotNull final Map<String, PartChoice> parts,
                                @NotNull final Map<String, String> recolors) {
        return new Look.Layered(new RigRef(new DocumentRef(RIG_ID)), body, parts, false, recolors);
    }

    /**
     * Returns a character with an own appearance.
     *
     * @param look     the look
     * @param variants the variants
     * @return the document
     */
    @NotNull
    private static ProjectDocument<CharacterContent> character(@NotNull final Look look,
                                                               @NotNull final List<Variant> variants) {
        return character(Optional.of(new Appearance(look, variants)), Optional.empty());
    }

    /**
     * Returns a character that inherits from nothing.
     *
     * @param appearance the own appearance
     * @param portraits  the own portraits
     * @return the document
     */
    @NotNull
    private static ProjectDocument<CharacterContent> character(@NotNull final Optional<Appearance> appearance,
                                                               @NotNull final Optional<Map<String, AssetRef>>
                                                                       portraits) {
        return new ProjectDocument<>(NpcApi.CHARACTER, id(70), "Mira",
                content(Optional.empty(), appearance, portraits));
    }

    /**
     * Returns the content of a character.
     *
     * @param inherits   the archetype inherited from
     * @param appearance the own appearance
     * @param portraits  the own portraits
     * @return the content
     */
    @NotNull
    private static CharacterContent content(@NotNull final Optional<ArchetypeRef> inherits,
                                            @NotNull final Optional<Appearance> appearance,
                                            @NotNull final Optional<Map<String, AssetRef>> portraits) {
        final CharacterValues all = CharacterValues.INHERIT_ALL;
        final CharacterValues values = new CharacterValues(all.name(), all.description(), all.role(), all.homes(),
                appearance, portraits, all.schedule(), all.relations(), all.social(), all.walkSpeed());
        return new CharacterContent("mira", List.of(), inherits, values, List.of(), Map.of(), OptionalInt.empty());
    }

    /**
     * Runs a check against some documents.
     *
     * @param check    the check
     * @param document the document checked
     * @param all      the project's documents
     * @param <T>      the content type
     * @return the problems reported
     */
    @NotNull
    private static <T> List<Problem> check(@NotNull final DocumentCheck<T> check,
                                           @NotNull final ProjectDocument<T> document,
                                           @NotNull final List<? extends ProjectDocument<?>> all) {
        final Context context = new Context(ProjectDocuments.of(all), new ArrayList<>());
        check.check(document, context);
        return context.problems();
    }

    /**
     * Reads a stored rig.
     *
     * @param resource the fixture's resource path
     * @return the rig
     */
    @NotNull
    private static RigContent read(@NotNull final String resource) {
        try {
            return RigContent.CODEC.parse(JsonNodeOps.INSTANCE, json(resource)).result().orElseThrow();
        } catch (final IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /**
     * Reads a JSON fixture.
     *
     * @param resource the fixture's resource path
     * @return the JSON
     * @throws IOException if the fixture cannot be read
     */
    @NotNull
    private static JsonNode json(@NotNull final String resource) throws IOException {
        try (InputStream in = Objects.requireNonNull(AppearanceDocumentsTest.class.getResourceAsStream(resource),
                resource)) {
            return JsonMapper.builder().build().readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /**
     * A check context over fixed documents that collects the problems.
     *
     * @param documents the project's documents
     * @param problems  the problems reported
     */
    private record Context(@NotNull ProjectDocuments documents, @NotNull List<Problem> problems)
            implements CheckContext {

        /**
         * Returns the project's name.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String project() {
            return "project";
        }

        /**
         * Returns no services.
         *
         * @return no services
         */
        @NotNull
        @Override
        public Services services() {
            return Services.none();
        }

        /**
         * Collects a problem.
         *
         * @param problem the problem
         */
        @Override
        public void report(@NotNull final Problem problem) {
            this.problems.add(problem);
        }
    }
}
