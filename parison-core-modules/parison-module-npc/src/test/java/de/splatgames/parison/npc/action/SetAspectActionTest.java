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
package de.splatgames.parison.npc.action;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.export.ExportedCharacter;
import de.splatgames.parison.npc.api.extension.AspectActions;
import de.splatgames.parison.npc.api.extension.AspectSet;
import de.splatgames.parison.npc.api.extension.CharacterAspect;
import de.splatgames.parison.npc.api.extension.SetAspect;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Tests that a module changes its own aspect on characters through the characters module's action, and only its own,
 * without touching any other aspect.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SetAspectActionTest {

    /**
     * The module that keeps a shop on characters.
     */
    static final ModuleId SHOPS = ModuleId.of("acme.shops");

    /**
     * The shop aspect's payload type.
     */
    public static final PayloadType SHOP = PayloadType.of(SHOPS, "shop");

    /**
     * Another module's aspect type.
     */
    static final PayloadType GIVER = PayloadType.of(ModuleId.of("acme.quests"), "giver");

    /**
     * The tool that opens or closes a character's shop.
     */
    static final ToolRef<ShopChange, ShopChanged> SHOP_SET = ToolRef.of(SHOPS, "shop_set", 1, ShopChange.class,
            ShopChanged.class);

    /**
     * The tool that tries to change another module's aspect.
     */
    static final ToolRef<ShopChange, ShopChanged> GIVER_SET = ToolRef.of(SHOPS, "giver_set", 1, ShopChange.class,
            ShopChanged.class);

    /**
     * Makes JSON.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return LongStream.range(0, 40);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a module's tool changes its own aspect and leaves every other aspect and its order as they were")
    void changesOnlyItsOwnAspect(final long seed) {
        final Random random = new Random(seed);
        final List<ContributedPayload> aspects = new ArrayList<>();
        if (random.nextBoolean()) {
            aspects.add(payload(GIVER, "quest", "q" + random.nextInt(9)));
        }
        final boolean hadShop = random.nextBoolean();
        if (hadShop) {
            aspects.add(payload(SHOP, "open", random.nextBoolean()));
        }
        if (random.nextBoolean()) {
            aspects.add(payload(PayloadType.of(ModuleId.of("acme.loot"), "drop"), "item", "i" + random.nextInt(9)));
        }
        final boolean open = random.nextBoolean();
        final ProjectDocument<CharacterContent> character = character("c1", aspects);

        final ToolRunResult<ShopChanged> result = shops().tool(SHOP_SET).documents(character)
                .call(new ShopChange("c1", open));

        final String when = "seed " + seed;
        assertThat(result.failure()).as(when).isNull();
        final List<ContributedPayload> expected = SetAspectAction.replace(aspects, SHOP,
                Optional.of(payload(SHOP, "open", open)));
        final boolean changed = !expected.equals(aspects);
        assertThat(result.requireOutput().changed()).as(when).isEqualTo(changed);
        if (changed) {
            final JsonNode stored = result.applied().assertStored().json(DocumentRef.of("c1")).get("aspects");
            assertThat(stored).as(when).isEqualTo(SetAspectAction.encode(expected));
            final List<ContributedPayload> others = aspects.stream().filter(aspect -> !aspect.type().equals(SHOP))
                    .toList();
            assertThat(expected.stream().filter(aspect -> !aspect.type().equals(SHOP)).toList()).as(when)
                    .isEqualTo(others);
            assertThat(expected.size()).as(when).isEqualTo(hadShop ? aspects.size() : aspects.size() + 1);
        } else {
            assertThat(result.edits()).as(when).isEmpty();
        }
    }

    @Test
    @DisplayName("a contributor's integration runs against the published presence")
    void integratesAgainstPresence() {
        final IntegrationOutcome outcome = ModuleTester.of(ShopsModule.class)
                .integrate(NpcApi.presence(SemanticVersion.of(0, 1, 0)));

        assertThat(outcome.refused()).isEmpty();
        assertThat(outcome.contributions()).extracting(contributed -> (Object) contributed.point())
                .containsExactly(NpcApi.ASPECTS);
    }

    @Test
    @DisplayName("a minimal exported character carries only its id and key, and the with methods change one part")
    void minimalExportedCharacter() {
        final ContributedPayload shop = new ContributedPayload(SHOP, new DataVersion(1),
                JsonNodeFactory.instance.objectNode().put("open", true));
        final ExportedCharacter character = ExportedCharacter.minimal("019a", "baker")
                .withFields(Map.of("mood", JsonNodeFactory.instance.stringNode("calm")))
                .withAspects(List.of(shop));

        assertThat(character.documentName()).isEqualTo("baker");
        assertThat(character.name()).isEmpty();
        assertThat(character.homes()).isEmpty();
        assertThat(character.fields()).containsOnlyKeys("mood");
        assertThat(character.aspects()).containsExactly(shop);
        assertThat(character.withName(null).aspects()).containsExactly(shop);
    }

    @Test
    @DisplayName("a module may not change another module's aspect, even when the input names it")
    void refusesAnotherModulesAspect() {
        final ProjectDocument<CharacterContent> character = character("c1", List.of(payload(GIVER, "quest", "q1")));

        final ToolRunResult<ShopChanged> result = shops().tool(GIVER_SET).documents(character)
                .call(new ShopChange("c1", true));

        assertThat(result.failure()).contains("may change only its own aspects", "acme.quests:giver");
        assertThat(result.edits()).isEmpty();
    }

    @Test
    @DisplayName("the action refuses an aspect that changed since it was read, and a call no module made")
    void refusesStaleAndUnowned() {
        final ProjectDocument<CharacterContent> character = character("c1", List.of(payload(SHOP, "open", true)));
        final ActionRunResult<AspectSet> fromBrowser = ModuleTester.of(NpcModule.class).action(AspectActions.SET)
                .documents(character).run(SetAspect.replacing("c1", payload(SHOP, "open", false),
                        payload(SHOP, "open", true)));
        assertThat(fromBrowser.failure()).contains("Aspects are changed by the module that keeps them");

        final ProjectDocument<CharacterContent> moved = character("c1", List.of(payload(SHOP, "open", false)));
        final ToolRunResult<ShopChanged> raced = shops().tool(SHOP_SET).documents(moved)
                .call(new ShopChange("c1", true, Optional.of(true)));
        assertThat(raced.failure()).contains("changed since it was read");
        assertThat(raced.edits()).isEmpty();

        final ToolRunResult<ShopChanged> missing = shops().tool(SHOP_SET).call(new ShopChange("gone", true));
        assertThat(missing.failure()).contains("There is no character or archetype gone");
    }

    /**
     * Returns the tester of the shops module, reading the characters module.
     *
     * @return the tester
     */
    @NotNull
    private static ModuleTester shops() {
        return ModuleTester.of(ShopsModule.class).reading(NpcModule.class);
    }

    /**
     * Returns a character with aspects.
     *
     * @param id      the id
     * @param aspects the aspects
     * @return the document
     */
    @NotNull
    private static ProjectDocument<CharacterContent> character(@NotNull final String id,
                                                               @NotNull final List<ContributedPayload> aspects) {
        return new ProjectDocument<>(NpcApi.CHARACTER, id, "Mira", new CharacterContent("mira", List.of(),
                Optional.<ArchetypeRef>empty(), CharacterValues.INHERIT_ALL, aspects, Map.of(), OptionalInt.empty()));
    }

    /**
     * Returns an aspect payload with one field, in version 1.
     *
     * @param type  the type
     * @param field the field
     * @param value the value
     * @return the payload
     */
    @NotNull
    static ContributedPayload payload(@NotNull final PayloadType type,
                                      @NotNull final String field,
                                      @NotNull final Object value) {
        return new ContributedPayload(type, new DataVersion(1), value instanceof final Boolean flag
                ? NODES.objectNode().put(field, flag) : NODES.objectNode().put(field, value.toString()));
    }

    /**
     * Sets a character's shop open or closed.
     *
     * @param call the call
     * @param type the aspect type to write
     * @return whether it changed
     * @throws ToolFailure if the characters module refuses
     */
    @NotNull
    static ToolResult<ShopChanged> set(@NotNull final ToolCall<ShopChange> call, @NotNull final PayloadType type)
            throws ToolFailure {
        final ShopChange input = call.input();
        final Optional<ContributedPayload> own = call.find(NpcApi.CHARACTER, DocumentRef.of(input.character()))
                .flatMap(found -> ContributedPayload.find(found.content().aspects(), type));
        final ContributedPayload read = input.read().map(open -> payload(type, "open", open)).orElse(own.orElse(null));
        if (!(call instanceof final ActionCall<?> actions)) {
            throw new ToolFailure("Tools run actions here");
        }
        try {
            final AspectSet set = actions.actions().run(AspectActions.SET, SetAspect.replacing(input.character(),
                    read, payload(type, "open", input.open())));
            return ToolResult.of(new ShopChanged(set.changed()), call.edits());
        } catch (final ActionFailure refused) {
            throw new ToolFailure(refused.getMessage());
        }
    }

    /**
     * The input of the shop tools.
     *
     * @param character the character
     * @param open      whether the shop is open
     * @param read      the shop's state the caller read, to make the action see a stale read; empty to read it
     */
    public record ShopChange(@ToolField("The character's id") @NotNull String character,
                             @ToolField("Whether the shop is open") boolean open,
                             @ToolField("The state read before") @NotNull Optional<Boolean> read) {

        /**
         * Creates an input that reads the shop first.
         *
         * @param character the character
         * @param open      whether the shop is open
         */
        public ShopChange(@NotNull final String character, final boolean open) {
            this(character, open, Optional.empty());
        }
    }

    /**
     * The output of the shop tools.
     *
     * @param changed whether the aspect changed
     */
    public record ShopChanged(@ToolField("Whether the aspect changed") boolean changed) {
    }

    /**
     * A module that keeps a shop on characters.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ShopsModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public ShopsModule() {
            // Nothing to set up: the declaration happens in define.
        }

        /**
         * Declares the module.
         *
         * @param module the declaration
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(SHOPS).version("1.0.0").requiresHost("^0.1").displayName("Shops")
                    .dependsOn(NpcApi.ID, "^0.1");
            module.payload(SHOP, new DataVersion(1), new ShopData());
            module.integration(ModuleId.of("core.npc"), () -> spec -> spec.contribute(NpcApi.ASPECTS,
                    CharacterAspect.of(SHOP, LocalizedText.of("Shop"))));
            module.tool(SHOP_SET, call -> set(call, SHOP)).title("Open or close a shop")
                    .description("Opens or closes a character's shop.").intent(ToolIntent.CHANGE);
            module.tool(GIVER_SET, call -> set(call, GIVER)).title("Change a quest giver")
                    .description("Tries to change another module's aspect.").intent(ToolIntent.CHANGE);
        }
    }

    /**
     * The data of the shop aspect: version 1 only.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ShopData implements DataFixerBootstrap {

        /**
         * Creates the bootstrap.
         */
        public ShopData() {
            // No state: the bootstrap only registers the schema.
        }

        /**
         * Registers version 1.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
        }

        /**
         * Registers no fixes.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // Version 1 is the first.
        }
    }
}
