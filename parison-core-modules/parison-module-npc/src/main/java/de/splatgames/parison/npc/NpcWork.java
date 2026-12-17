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

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.npc.api.NpcApi;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The work the Characters module offers on the welcome page: people who pick it find the cast, the characters and the
 * archetypes in front of them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NpcWork {

    /**
     * The activity of creating characters: naming them, giving them a look, a home and a day.
     */
    static final String CREATE_CHARACTERS = "create-characters";

    /**
     * Not instantiated: the declarations are functions.
     */
    private NpcWork() {
    }

    /**
     * Declares the activity.
     *
     * @param module the module's specification
     * @throws NullPointerException if {@code module} is {@code null}
     */
    static void declare(@NotNull final ModuleSpec module) {
        Objects.requireNonNull(module, "module");
        module.activity(CREATE_CHARACTERS)
                .displayName("Create characters")
                .displayName("de", "Figuren anlegen")
                .displayName("ja", "キャラクターを作る")
                .description("Give the game's characters a name, a look, a home and a day")
                .description("de", "Den Figuren des Spiels Namen, Aussehen, Zuhause und einen Tagesablauf geben")
                .description("ja", "ゲームのキャラクターに名前、見た目、住まい、一日の予定を与えます")
                .areas(NpcApi.CHARACTER, NpcApi.ARCHETYPE, NpcApi.CAST);
    }
}
