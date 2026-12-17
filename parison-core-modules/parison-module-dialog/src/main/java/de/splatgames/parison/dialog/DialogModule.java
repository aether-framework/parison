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

package de.splatgames.parison.dialog;

import de.splatgames.parison.dialog.agent.DialogAgent;
import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.api.NodeKind;
import de.splatgames.parison.dialog.document.DialogDocuments;
import de.splatgames.parison.dialog.example.ExampleAction;
import de.splatgames.parison.dialog.play.PlayAction;
import de.splatgames.parison.dialog.texts.DialogTextActions;
import de.splatgames.parison.dialog.texts.DialogsOnTranslation;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import org.jetbrains.annotations.NotNull;

/**
 * The Dialogs module, {@code core.dialog}: the conversations of a game.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogModule implements ParisonModule {

    /**
     * The module's id, {@code core.dialog}.
     */
    @NotNull
    public static final ModuleId ID = DialogApi.ID;

    /**
     * Creates the module; the platform creates it through the manifest's main class.
     */
    public DialogModule() {
        // Nothing to set up: the declaration happens in define.
    }

    /**
     * Declares the module, its dialog document, the point where other modules add kinds of nodes, the action that
     * plays a conversation, the one that stores typed texts, and the modules it builds on: the world for conditions and
     * what the game remembers, translation for what is said (which keeps the texts of a conversation in step with it),
     * and characters for who says it.
     *
     * @param module the declaration
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.legal().license("Apache-2.0").copyright("2026 Splatgames.de Software and Contributors");
        module.id(ID)
                .version("0.1.0")
                .requiresHost("^0.1")
                .displayName("Dialogs")
                .displayName("de", "Dialoge")
                .displayName("ja", "会話")
                .description("The conversations of a game: who says what, and what the player can answer")
                .description("de", "Die Gespräche eines Spiels: wer was sagt und was der Spieler antworten kann")
                .description("ja", "ゲームの会話：誰が何を話し、プレイヤーがどう答えられるか")
                .icon("messages-square");
        DialogDocuments.define(module);
        module.extensionPoint(DialogApi.NODE_KINDS, NodeKind::describe);
        PlayAction.define(module);
        DialogTextActions.define(module);
        ExampleAction.define(module);
        DialogAgent.declare(module);
        DialogReleases.declare(module);
        final ModuleId world = ModuleId.of("core.world");
        module.dependsOn(world, "^0.1")
                .dependencyReason(world, "for conditions and what the game remembers")
                .dependencyReason(world, "de", "für Bedingungen und das, was das Spiel sich merkt")
                .dependencyReason(world, "ja", "条件とゲームが記憶する内容のため");
        final ModuleId translation = ModuleId.of("core.translation");
        module.dependsOn(translation, "^0.1")
                .dependencyReason(translation, "for what is said, in every language of the project")
                .dependencyReason(translation, "de", "für das Gesagte in jeder Sprache des Projekts")
                .dependencyReason(translation, "ja", "プロジェクトの全言語でのセリフのため")
                .integration(translation, DialogsOnTranslation::new);
        final ModuleId characters = ModuleId.of("core.npc");
        module.dependsOn(characters, "^0.1")
                .dependencyReason(characters, "for who takes part in a conversation")
                .dependencyReason(characters, "de", "für die Figuren, die an einem Gespräch teilnehmen")
                .dependencyReason(characters, "ja", "会話に参加するキャラクターのため");
    }

    /**
     * Names the module.
     *
     * @return {@code DialogModule[core.dialog]}
     */
    @NotNull
    @Override
    public String toString() {
        return "DialogModule[" + ID.value() + "]";
    }
}
