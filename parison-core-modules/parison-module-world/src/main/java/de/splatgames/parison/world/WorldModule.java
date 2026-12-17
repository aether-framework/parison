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

package de.splatgames.parison.world;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.world.action.EvaluateAction;
import de.splatgames.parison.world.agent.WorldAgent;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.document.WorldCheck;
import de.splatgames.parison.world.document.WorldData;
import de.splatgames.parison.world.map.WorldOnMaps;
import de.splatgames.parison.world.service.Descriptions;
import de.splatgames.parison.world.service.WorldService;
import org.jetbrains.annotations.NotNull;

/**
 * The World module: the game calendar, the flags and variables of a project, and the conditions other modules
 * evaluate against them.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorldModule implements ParisonModule {

    /**
     * The module's id, {@code core.world}.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("core.world");

    /**
     * The Map module's id, named by its text so that defining the module never loads the Map module's classes.
     */
    @NotNull
    private static final String MAPS = "core.map";

    /**
     * Creates the module; the platform creates it through the manifest's main class.
     */
    public WorldModule() {
        // Nothing to set up: the declaration happens in define.
    }

    /**
     * Declares the module: its reference kinds, its one world document per project, its service with the extension
     * points for terms, situation inputs and calendar presets, its evaluate action and the passage on maps.
     *
     * @param module the declaration
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.legal().license("Apache-2.0").copyright("2026 Splatgames.de Software and Contributors");
        module.id(ID)
                .version("0.1.0")
                .requiresHost("^0.1")
                .displayName("World")
                .displayName("de", "Welt")
                .displayName("ja", "ワールド")
                .description("The game calendar, flags and variables, and the conditions that read them")
                .description("de", "Spielkalender, Schalter und Variablen und die Bedingungen, die sie lesen")
                .description("ja", "ゲーム内カレンダー、フラグと変数、それらを読む条件")
                .icon("globe");
        module.referenceKind(WorldApi.FLAG_KIND);
        module.referenceKind(WorldApi.VARIABLE_KIND);
        module.document(WorldApi.WORLD)
                .displayName("World")
                .displayName("de", "Welt")
                .displayName("ja", "ワールド")
                .description("The game calendar, the flags and variables, and how maps follow the situation")
                .description("de", "Spielkalender, Schalter und Variablen und wie Karten der Situation folgen")
                .description("ja", "ゲーム内カレンダー、フラグと変数、マップが状況に従う方法")
                .icon("globe")
                .codec(RecordCodecs.derive(WorldSettings.class))
                .data(WorldData.CURRENT, new WorldData())
                .initial(() -> WorldSettings.EMPTY)
                .onePerProject()
                .check(new WorldCheck());
        module.service(WorldApi.WORLD_SERVICE, "1.0", WorldService::open)
                .extensionPoint(WorldApi.CONDITION_TERMS, Descriptions::term)
                .extensionPoint(WorldApi.SITUATION_INPUTS, Descriptions::input)
                .extensionPoint(WorldApi.CALENDAR_PRESETS, Descriptions::preset);
        module.action(WorldApi.EVALUATE, new EvaluateAction())
                .title("Evaluate a condition")
                .intent(ToolIntent.READ)
                .documents(WorldApi.WORLD);
        WorldAgent.declare(module);
        WorldReleases.declare(module);
        final ModuleId maps = ModuleId.of(MAPS);
        module.dependsOn(maps, "^0.1")
                .dependencyReason(maps, "for doors and stairs that lead from one map to another")
                .dependencyReason(maps, "de", "für Türen und Treppen, die von einer Karte zur nächsten führen")
                .dependencyReason(maps, "ja", "マップ間をつなぐ扉や階段のため")
                .integration(maps, () -> new WorldOnMaps());
    }

    /**
     * Names the module.
     *
     * @return {@code WorldModule[core.world]}
     */
    @NotNull
    @Override
    public String toString() {
        return "WorldModule[" + ID.value() + "]";
    }
}
