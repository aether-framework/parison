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

package de.splatgames.parison.examples.extension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.examples.maps.MapsModule;
import de.splatgames.parison.examples.maps.SpawnListFormat;
import de.splatgames.parison.examples.maps.SpawnMap;
import de.splatgames.parison.examples.maps.api.MapsApi;
import de.splatgames.parison.examples.maps.api.Spawn;
import de.splatgames.parison.examples.npc.NpcModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.extension.IntegrationDefinition;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the extension examples: the map editor as host, the characters module as contributor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExtensionExamplesTest {

    @Test
    @DisplayName("the characters module integrates with the map editor and loads without it")
    void contributorTestsBothSides() {
        final ModuleDefinition alone = ExtensionExamples.testIntegration();

        assertThat(alone.id()).isEqualTo(NpcModule.ID);
        assertThat(ModuleManifest.of(alone, NpcModule.class).formatVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("the spawn list refuses an id with a space before writing, in words, and writes the others")
    void spawnListRefusesSpacedIds() {
        final Optional<FormatRefusal> refusal = ExtensionExamples.testFormatRefusal();

        assertThat(refusal).hasValueSatisfying(refused -> {
            assertThat(refused.reason().text()).contains("cannot hold an id with a space");
            assertThat(refused.reason().translations()).containsKeys("de", "ja");
            assertThat(refused.instead()).isEmpty();
        });
        final ModuleTester tester = ModuleTester.of(MapsModule.class);
        final SpawnMap plain = new SpawnMap(List.of(new Spawn("north-gate", "guard")));
        assertThat(tester.refusal(MapsModule.MAP, "spawn-list", plain)).isEmpty();
        assertThatThrownBy(() -> tester.export(MapsModule.MAP, "spawn-list", new SpawnMap(List.of(
                new Spawn("north gate", "guard"))))).isInstanceOf(AssertionError.class)
                .hasMessageContaining("refuses the document");
    }

    @Test
    @DisplayName("a described point gives the browser each spawn kind's label")
    void describesSpawnKinds() {
        final ModuleDefinition maps = ModuleDefinition.of(module -> {
            module.id(MapsApi.ID).version("1.0.0").requiresHost("^0.1").displayName("Maps");
            ExtensionExamples.declareDescribedPoint(module);
        });
        final IntegrationOutcome npc = ModuleTester.of(NpcModule.class).integrate(ModulePresence.of(maps));

        assertThat(maps.describes(MapsApi.SPAWN_KINDS.id())).isTrue();
        assertThat(npc.contributions()).singleElement().satisfies(kind -> assertThat(maps.describe(kind)
                .orElseThrow().toString()).isEqualTo("{\"label\":\"NPC\"}"));
    }

    @Test
    @DisplayName("the map editor's export writes what the contributed spawn kinds say, and nothing without them")
    void hostExportsContributions() {
        final ModuleDefinition maps = ModuleDefinition.of(new MapsModule());
        final IntegrationOutcome npc = ModuleTester.of(NpcModule.class).integrate(ModulePresence.of(maps));
        final FormatContext context = FormatContext.of(Extensions.from(npc.contributions()), ProjectDocuments.none());
        final SpawnMap map = new SpawnMap(List.of(new Spawn("Bram", "NPC"), new Spawn("chest-1", "Item")));

        assertThat(maps.extensionPoints()).containsExactly(MapsApi.SPAWN_KINDS);
        assertThat(new SpawnListFormat().write(map, context).text("spawns.txt"))
                .isEqualTo("Bram NPC npc=bram\nchest-1 Item\n");
        assertThat(new SpawnListFormat().write(map).text("spawns.txt")).isEqualTo("Bram NPC\nchest-1 Item\n");
        assertThat(ExtensionExamples.spawnKindLabels(context)).containsExactly("NPC");
        assertThat(ExtensionExamples.spawnKindLabels(FormatContext.empty())).isEmpty();
    }

    @Test
    @DisplayName("the characters module adds a roster format to the map editor's maps, written for their data version")
    void contributesAFormat() {
        final ModuleDefinition maps = ModuleDefinition.of(new MapsModule());
        final IntegrationOutcome outcome = IntegrationDefinition.of(MapsApi.ID,
                () -> ExtensionExamples::contributeRosterFormat).run(NpcModule.ID, ModulePresence.of(maps));

        assertThat(outcome.refused()).isEmpty();
        assertThat(outcome.formats()).extracting(ContributedFormat::id).containsExactly("acme.maps/map/npc-roster");
        final ContributedFormat<?> roster = outcome.formats().getFirst();
        assertThat(roster.contributor()).isEqualTo(ModuleId.of("acme.npc"));
        assertThat(new ExtensionExamples.NpcRosterFormat().write(new SpawnMap(List.of(new Spawn("Bram", "NPC"),
                new Spawn("chest-1", "Item"), new Spawn("Ilse", "NPC")))).text("npcs.txt")).isEqualTo("Bram\nIlse\n");
    }
}
