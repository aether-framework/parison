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

package de.splatgames.parison.map.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.agent.MapAgent;
import de.splatgames.parison.map.api.agent.MapChecking.CheckMap;
import de.splatgames.parison.map.tiled.Target;
import de.splatgames.parison.map.tiled.TmxFormat;
import de.splatgames.parison.module.api.prompt.PromptMessage;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ResourceRun;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the TMX resource and the "check this map" prompt.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapContentTest {

    /**
     * The module under test.
     */
    private static final ModuleTester MAPS = ModuleTester.of(MapModule.class);

    @Test
    @DisplayName("lists every readable map as a TMX file and reads it as the export writes it")
    void readsTmx() throws ToolFailure {
        final ResourceRun run = MAPS.resource(MapAgent.MAP_TMX).documents(MapFixtures.village(), MapFixtures.wilds());

        final List<ResourceEntry> entries = run.list();
        final ResourceContent village = run.read(Map.of("map", MapFixtures.VILLAGE));

        assertThat(entries).extracting(entry -> entry.uri().value()).containsExactlyInAnyOrder(
                "parison://projects/test-project/modules/core.map/maps/" + MapFixtures.VILLAGE + ".tmx",
                "parison://projects/test-project/modules/core.map/maps/" + MapFixtures.WILDS + ".tmx");
        assertThat(entries).extracting(ResourceEntry::name).contains("Village.tmx");
        assertThat(village.mimeType()).isEqualTo("application/xml");
        assertThat(village.text()).isEqualTo(new String(new TmxFormat(Target.CURRENT).write(MapFixtures.village()
                .content()).bytes(TmxFormat.FILE), StandardCharsets.UTF_8));
        run.assertListedReadable();
        run.assertForgets(MapFixtures.village());
        assertThatThrownBy(() -> run.read(Map.of("map", "nothing"))).isInstanceOf(ToolFailure.class)
                .hasMessageContaining("There is no map nothing you may read");
    }

    @Test
    @DisplayName("the prompt names the map and the tools to check it with, and changes nothing before asking")
    void rendersTheCheck() throws ToolFailure {
        final List<PromptMessage> messages = MAPS.prompt(MapAgent.CHECK_MAP).documents(MapFixtures.village())
                .render(new CheckMap(MapFixtures.VILLAGE)).messages();

        assertThat(messages).hasSize(1);
        assertThat(messages.getFirst().text()).startsWith("Check the map \"Village\" (id " + MapFixtures.VILLAGE + ")")
                .contains("map__map_read", "map__problems_list", "map__objects_read", "map__cells_read",
                        "Change nothing until I agree.");
        assertThatThrownBy(() -> MAPS.prompt(MapAgent.CHECK_MAP).documents(MapFixtures.wilds())
                .render(new CheckMap(MapFixtures.VILLAGE))).isInstanceOf(ToolFailure.class);
        assertThat(MAPS.prompt(MapAgent.CHECK_MAP).documents(MapFixtures.village())
                .render(Map.of("map", MapFixtures.VILLAGE)).messages()).hasSize(1);
    }
}
