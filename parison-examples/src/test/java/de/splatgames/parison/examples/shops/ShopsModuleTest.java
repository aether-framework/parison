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

package de.splatgames.parison.examples.shops;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.Characters;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.export.ExportedCharacter;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of the shops example: every part a module adds to characters, tested only through the public module API and
 * {@link ModuleTester}, as a module author tests it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ShopsModuleTest {

    /**
     * A shop that sells bread and a ware with a price below zero.
     */
    private static final Shop CHEAP = new Shop(true, List.of(new Shop.Ware("bread", 3), new Shop.Ware("gift", -1)));

    @Test
    @DisplayName("the module declares itself, and both integrations contribute without a refusal")
    void integrates() {
        final ModuleTester tester = ModuleTester.of(ShopsModule.class);
        assertThat(tester.definition().id()).isEqualTo(ShopsModule.ID);

        final IntegrationOutcome characters = tester.integrate(NpcApi.presence(SemanticVersion.of(0, 1, 0)));
        assertThat(characters.refused()).isEmpty();
        assertThat(characters.contributions()).hasSize(2);
        assertThat(characters.viewFormats()).hasSize(1);

        final IntegrationOutcome world = tester.integrate(new ModulePresence(WorldApi.ID, SemanticVersion.of(0, 1, 0),
                "World", List.of(WorldApi.CONDITION_TERMS)));
        assertThat(world.refused()).isEmpty();
        assertThat(world.contributions()).hasSize(1);
    }

    @Test
    @DisplayName("the check reports a ware below zero at the character's aspects, and nothing for a fair shop")
    void checksPrices() {
        final List<Problem> problems = new ArrayList<>();
        final ProjectDocument<CharacterContent> mira = character("c1", shop(CHEAP));

        new PriceCheck().check(mira, CheckContext.of(ProjectDocuments.of(List.of(mira)), problems::add));
        assertThat(problems).singleElement().satisfies(problem -> {
            assertThat(problem.code()).isEqualTo("negative-price");
            assertThat(problem.message()).contains("gift", "Mira");
            assertThat(problem.place().path().toString()).isEqualTo("/aspects");
        });

        problems.clear();
        final ProjectDocument<CharacterContent> fair = character("c2", shop(new Shop(false,
                List.of(new Shop.Ware("bread", 3)))));
        new PriceCheck().check(fair, CheckContext.of(ProjectDocuments.of(List.of(fair)), problems::add));
        assertThat(problems).isEmpty();
    }

    @Test
    @DisplayName("the view format writes the price list of a character with a shop, and no file without one")
    void writesPriceLists() {
        final FileSet files = new ShopListFormat().write(ExportedCharacter.minimal("c1", "mira")
                .withAspects(List.of(shop(CHEAP))));
        assertThat(files.text("mira.shop.txt")).isEqualTo("bread=3\ngift=-1\n");

        assertThat(new ShopListFormat().write(ExportedCharacter.minimal("c2", "bram")).size()).isZero();
        final ContributedPayload future = new ContributedPayload(ShopsModule.SHOP,
                new DataVersion(2), shop(CHEAP).data());
        assertThat(new ShopListFormat().write(ExportedCharacter.minimal("c3", "lena").withAspects(List.of(future)))
                .size()).as("a shop in a version the module does not know is left out").isZero();
    }

    @Test
    @DisplayName("the term reads the resolved shop through the characters service, unknown without it")
    void termReadsTheShop() {
        final Situation noon = new Situation(720, "monday", Optional.empty(), 1, Map.of(), Map.of(), Map.of());
        final ConditionScope mira = ConditionScope.of(DocumentRef.of("c1"));
        final ServiceCall call = ServiceCall.of("project-1", new ServiceCaller("person-1", WorldApi.ID),
                ProjectDocuments.of(List.of()));
        final Services services = Services.of(call, List.of(ServiceDefinition.of(NpcApi.CHARACTERS, "1.0",
                ignored -> new OneShop(CharacterRef.of("c1"), shop(CHEAP)))));

        assertThat(new ShopOpenTerm().evaluate(TermContext.of(noon, WorldSettings.EMPTY, Subject.THIS, Map.of(), mira,
                services)).truth()).isEqualTo(Truth.TRUE);
        assertThat(new ShopOpenTerm().evaluate(TermContext.of(noon, WorldSettings.EMPTY, Subject.THIS, Map.of(),
                ConditionScope.of(DocumentRef.of("c2")), services)).truth()).isEqualTo(Truth.UNKNOWN);
        assertThat(new ShopOpenTerm().evaluate(TermContext.of(noon, WorldSettings.EMPTY, Subject.THIS, Map.of(), mira))
                .truth()).as("without the service the answer is unknown, never false").isEqualTo(Truth.UNKNOWN);
    }

    @Test
    @DisplayName("the agent tool opens a shop through the characters module's action and keeps its wares")
    void toolOpensTheShop() {
        final ModuleTester tester = ModuleTester.of(ShopsModule.class).reading(NpcModule.class);
        final Shop closed = new Shop(false, List.of(new Shop.Ware("bread", 3)));

        final ToolRunResult<ShopAgent.ShopOpened> opened = tester.tool(ShopAgent.OPEN)
                .documents(character("c1", shop(closed))).call(new ShopAgent.OpenShop("c1", true));
        assertThat(opened.failure()).isNull();
        assertThat(opened.output()).isEqualTo(new ShopAgent.ShopOpened(true));
        final CharacterContent stored = opened.applied().assertStored().document(NpcApi.CHARACTER, "c1");
        assertThat(ContributedPayload.find(stored.aspects(), ShopsModule.SHOP, ShopData.CURRENT, Shop.CODEC))
                .contains(new Shop(true, closed.wares()));

        final ToolRunResult<ShopAgent.ShopOpened> again = tester.tool(ShopAgent.OPEN)
                .documents(new ProjectDocument<>(NpcApi.CHARACTER, "c1", "Mira", stored))
                .call(new ShopAgent.OpenShop("c1", true));
        assertThat(again.output()).isEqualTo(new ShopAgent.ShopOpened(false));

        final ToolRunResult<ShopAgent.ShopOpened> added = tester.tool(ShopAgent.OPEN)
                .documents(character("c2")).call(new ShopAgent.OpenShop("c2", false));
        assertThat(added.output()).isEqualTo(new ShopAgent.ShopOpened(true));

        assertThat(tester.tool(ShopAgent.OPEN).call(new ShopAgent.OpenShop("gone", true)).failure()).isNotNull();
    }

    /**
     * Returns the payload of a shop in its current version.
     *
     * @param shop the shop
     * @return the payload
     */
    @NotNull
    private static ContributedPayload shop(@NotNull final Shop shop) {
        return ContributedPayload.of(ShopsModule.SHOP, ShopData.CURRENT, Shop.CODEC, shop);
    }

    /**
     * Returns a character named Mira without an archetype.
     *
     * @param id      the document id
     * @param aspects its own aspects
     * @return the document
     */
    @NotNull
    private static ProjectDocument<CharacterContent> character(@NotNull final String id,
                                                               @NotNull final ContributedPayload... aspects) {
        return new ProjectDocument<>(NpcApi.CHARACTER, id, "Mira", new CharacterContent("mira", List.of(),
                Optional.<ArchetypeRef>empty(), CharacterValues.INHERIT_ALL, List.of(aspects), Map.of(),
                OptionalInt.empty()));
    }

    /**
     * A characters service that knows one character with one aspect, as a term's test needs it.
     *
     * @param character the character
     * @param aspect    its aspect
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record OneShop(@NotNull CharacterRef character, @NotNull ContributedPayload aspect) implements Characters {

        /**
         * Returns the one character.
         *
         * @return the character
         */
        @NotNull
        @Override
        public List<CharacterRef> characters() {
            return List.of(this.character);
        }

        /**
         * Returns no values; the term does not read them.
         *
         * @param asked the character
         * @return empty
         */
        @NotNull
        @Override
        public Optional<CharacterValues> resolved(@NotNull final CharacterRef asked) {
            return Optional.empty();
        }

        /**
         * Returns the aspect of the one character.
         *
         * @param asked the character
         * @param type  the payload type
         * @return the aspect, if the character and the type match
         */
        @NotNull
        @Override
        public Optional<ContributedPayload> aspect(@NotNull final CharacterRef asked, @NotNull final PayloadType type) {
            return asked.equals(this.character) && type.equals(this.aspect.type()) ? Optional.of(this.aspect)
                    : Optional.empty();
        }
    }
}
