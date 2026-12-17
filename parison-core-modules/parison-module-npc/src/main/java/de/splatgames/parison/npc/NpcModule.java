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

package de.splatgames.parison.npc;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.npc.action.SetAspectAction;
import de.splatgames.parison.npc.action.SimulateAction;
import de.splatgames.parison.npc.agent.NpcAgent;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.extension.CharacterAspect;
import de.splatgames.parison.npc.appearance.RigCreation;
import de.splatgames.parison.npc.appearance.RigDocuments;
import de.splatgames.parison.npc.character.CharacterCreation;
import de.splatgames.parison.npc.character.CharacterDocuments;
import de.splatgames.parison.npc.check.ScheduleChecks;
import de.splatgames.parison.npc.integration.map.NpcOnMaps;
import de.splatgames.parison.npc.integration.translation.CharacterTextActions;
import de.splatgames.parison.npc.integration.translation.NpcOnTranslation;
import de.splatgames.parison.npc.relation.RelationCheck;
import de.splatgames.parison.npc.schedule.WhereaboutsService;
import de.splatgames.parison.npc.service.CharacterService;
import de.splatgames.parison.npc.social.SocialCheck;
import org.jetbrains.annotations.NotNull;

/**
 * The Characters module: the characters of a project, their archetypes, looks, homes and schedules.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NpcModule implements ParisonModule {

    /**
     * The module's id, {@code core.npc}.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("core.npc");

    /**
     * Creates the module; the platform creates it through the manifest's main class.
     */
    public NpcModule() {
        // Nothing to set up: the declaration happens in define.
    }

    /**
     * Declares the module, its character, archetype and cast documents with the kinds of references into them, the
     * aspects other modules add to characters, the characters and whereabouts services, the checks of relations and
     * birthdays, the actions that keep a character's texts in Translation, and the modules it builds on: the world
     * for conditions and the calendar, translation for names and speakers, and maps for homes and stops.
     *
     * @param module the declaration
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.legal().license("Apache-2.0").copyright("2026 Splatgames.de Software and Contributors");
        module.id(ID)
                .version("0.1.0")
                .requiresHost("^0.1")
                .displayName("Characters")
                .displayName("de", "Figuren")
                .displayName("ja", "キャラクター")
                .description("The characters of a game: who they are, how they look, where they live")
                .description("de", "Die Figuren eines Spiels: wer sie sind, wie sie aussehen, wo sie leben")
                .description("ja", "ゲームのキャラクター：人物、見た目、住まい")
                .icon("users");
        CharacterDocuments.define(module);
        RigDocuments.define(module);
        SimulateAction.define(module);
        SetAspectAction.define(module);
        ScheduleChecks.define(module);
        module.extensionPoint(NpcApi.ASPECTS, CharacterAspect::describe)
                .extensionPoint(NpcApi.CHECKS)
                .service(NpcApi.CHARACTERS, "1.0", CharacterService::open)
                .service(NpcApi.WHEREABOUTS, "1.0", WhereaboutsService::open)
                .check(new RelationCheck(), NpcApi.CHARACTER, NpcApi.ARCHETYPE, NpcApi.CAST)
                .check(new SocialCheck(), NpcApi.CHARACTER, NpcApi.ARCHETYPE, NpcApi.CAST);
        CharacterTextActions.declare(module);
        CharacterCreation.declare(module);
        RigCreation.declare(module);
        NpcWork.declare(module);
        NpcAgent.declare(module);
        NpcReleases.declare(module);
        final ModuleId world = ModuleId.of("core.world");
        module.dependsOn(world, "^0.1")
                .dependencyReason(world, "for its calendar and clock, which schedules run on")
                .dependencyReason(world, "de", "für Kalender und Uhr, nach denen Tagesabläufe laufen")
                .dependencyReason(world, "ja", "スケジュールが従う暦と時計のため");
        final ModuleId translation = ModuleId.of("core.translation");
        module.dependsOn(translation, "^0.1")
                .dependencyReason(translation, "for names and lines in every language of the project")
                .dependencyReason(translation, "de", "für Namen und Sätze in jeder Sprache des Projekts")
                .dependencyReason(translation, "ja", "プロジェクトの全言語での名前とセリフのため")
                .integration(translation, () -> new NpcOnTranslation());
        final ModuleId maps = ModuleId.of("core.map");
        module.dependsOn(maps, "^0.1")
                .dependencyReason(maps, "to place characters on maps")
                .dependencyReason(maps, "de", "um Figuren auf Karten zu platzieren")
                .dependencyReason(maps, "ja", "マップにキャラクターを配置するため")
                .integration(maps, () -> new NpcOnMaps());
    }

    /**
     * Names the module.
     *
     * @return {@code NpcModule[core.npc]}
     */
    @NotNull
    @Override
    public String toString() {
        return "NpcModule[" + ID.value() + "]";
    }
}
