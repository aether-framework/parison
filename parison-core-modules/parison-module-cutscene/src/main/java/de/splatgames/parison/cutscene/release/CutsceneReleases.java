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


package de.splatgames.parison.cutscene.release;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.release.ChangeKind;
import org.jetbrains.annotations.NotNull;

/**
 * The release notes of the Cutscenes module: what a project gains from scenes written as steps, played back to see
 * their timing, checked before they reach a game, and handed over as files.
 *
 * <p>{@link de.splatgames.parison.cutscene.CutsceneModule#define(ModuleSpec)} calls {@link #declare(ModuleSpec)}, so
 * the history grows here and not in the module's declaration. Each release has a method of its own, newest first;
 * every text is written in English, German and Japanese, which the module's test asserts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CutsceneReleases {

    /**
     * The area of making a scene: its steps, its words and how long it takes.
     */
    @NotNull
    static final String MAKING = "making";

    /**
     * The area of getting a scene ready: the checks, the files and the agents.
     */
    @NotNull
    static final String READY = "ready";

    /**
     * Not instantiable.
     */
    private CutsceneReleases() {
    }

    /**
     * Declares the areas and every release of the module, newest first.
     *
     * @param module the module's specification
     */
    public static void declare(@NotNull final ModuleSpec module) {
        module.area(MAKING).name("Making a scene").name("de", "Eine Szene machen").name("ja", "シーンを作る");
        module.area(READY).name("Getting it ready").name("de", "Sie fertig machen").name("ja", "仕上げる");
        declareFirst(module);
    }

    /**
     * Declares release 0.1.0: scenes of steps with their words in every language, a timeline that shows how long it
     * takes, checks, a file in an open format and tools for agents.
     *
     * @param module the module's specification
     */
    private static void declareFirst(@NotNull final ModuleSpec module) {
        module.release("0.1.0")
                .on("2026-12-18")
                .headline("Scenes for your game, one step at a time")
                .headline("de", "Szenen für dein Spiel, Schritt für Schritt")
                .headline("ja", "ゲームのシーンを、ひとつずつ")
                .lead("Say who walks where, who says what and what changes. Parison shows how long it takes and "
                        + "what could go wrong, and hands the scene to your game as a file.")
                .lead("de", "Sag, wer wohin geht, wer was sagt und was sich ändert. Parison zeigt, wie lange es "
                        + "dauert und was schiefgehen könnte, und gibt die Szene als Datei an dein Spiel weiter.")
                .lead("ja", "誰がどこへ歩き、何を話し、何が変わるかを書きます。かかる時間や起こりうる問題を示し、"
                        + "シーンをファイルとしてゲームに渡せます。")
                .highlight("steps")
                    .title("A scene is a list of steps")
                    .title("de", "Eine Szene ist eine Liste von Schritten")
                    .title("ja", "シーンはステップの並び")
                    .text("Place people, let them walk and speak, move the camera, play sounds, change what the "
                            + "game remembers. Steps can start together or one after another, and \"if\" takes "
                            + "different ways through the scene.")
                    .text("de", "Setze Figuren, lass sie gehen und sprechen, bewege die Kamera, spiele Klänge, "
                            + "ändere, was das Spiel sich merkt. Schritte starten zusammen oder nacheinander, „Wenn“ "
                            + "verzweigt die Szene.")
                    .text("ja", "人物を配置し、歩かせ、話させ、カメラを動かし、音を鳴らし、ゲームが覚えることを"
                            + "変えられます。ステップは同時にも順番にも始められ、「もし」でシーンの道が分かれます。")
                    .in(MAKING)
                .and()
                .feature(ChangeKind.NEW, "timing")
                    .title("See how long it takes")
                    .title("de", "Sieh, wie lange es dauert")
                    .title("ja", "かかる時間がわかる")
                    .text("Parison works out when each step starts, how long a line is read in every language and "
                            + "how long each way through the scene is. Where it cannot know, it says so instead of "
                            + "guessing a number.")
                    .text("de", "Parison rechnet aus, wann jeder Schritt beginnt, wie lange eine Zeile in jeder "
                            + "Sprache gelesen wird und wie lang jeder Weg ist. Wo es das nicht wissen kann, sagt "
                            + "es das, statt zu raten.")
                    .text("ja", "各ステップがいつ始まるか、セリフが各言語でどれだけの時間で読まれるか、シーンの"
                            + "各ルートがどれだけ長いかを計算します。わからないところは、数字を推測せずにそう伝えます。")
                    .in(MAKING)
                .and()
                .feature(ChangeKind.NEW, "words")
                    .title("Words in every language of the project")
                    .title("de", "Texte in jeder Sprache des Projekts")
                    .title("ja", "プロジェクトの全言語のセリフ")
                    .text("A line is written once and translated like any other text. Delete a line and it waits "
                            + "aside, still yours, until you put it back or let it go.")
                    .text("de", "Eine Zeile wird einmal geschrieben und wie jeder andere Text übersetzt. Löschst du "
                            + "eine Zeile, wartet sie beiseite und bleibt deine, bis du sie zurückholst oder "
                            + "loslässt.")
                    .text("ja", "セリフは一度書けば、他のテキストと同じように翻訳できます。セリフを消しても脇に残り、"
                            + "戻すか手放すまであなたのものです。")
                    .in(MAKING)
                .and()
                .feature(ChangeKind.NEW, "checks")
                    .title("Problems found before the players find them")
                    .title("de", "Probleme finden, bevor es die Spielenden tun")
                    .title("ja", "プレイヤーより先に問題を見つける")
                    .text("Parison points at people or places that are missing, steps that never run and light that "
                            + "flashes too fast. A scene that flashes is exported only after you say yes to exactly "
                            + "that flashing.")
                    .text("de", "Parison zeigt auf fehlende Figuren und Orte, Schritte, die nie laufen, und Licht, "
                            + "das zu schnell blitzt. Eine Szene, die blitzt, wird erst exportiert, wenn du genau "
                            + "diesem Blitzen zustimmst.")
                    .text("ja", "いない人物や場所、実行されないステップ、速すぎる点滅を指摘します。点滅するシーンは、"
                            + "その点滅に同意した場合にだけ書き出されます。")
                    .in(READY)
                .and()
                .feature(ChangeKind.NEW, "export")
                    .title("Hand a scene to your game")
                    .title("de", "Gib eine Szene an dein Spiel weiter")
                    .title("ja", "シーンをゲームに渡す")
                    .text("Export a scene as an open file that any engine can read, with every language beside "
                            + "each line and every problem listed. Engine add-ons can offer their own formats.")
                    .text("de", "Exportiere eine Szene als offene Datei, die jede Engine lesen kann, mit jeder "
                            + "Sprache neben jeder Zeile und allen Problemen aufgelistet. Engine-Add-ons können "
                            + "eigene Formate anbieten.")
                    .text("ja", "どのエンジンでも読めるオープンな形式のファイルとして書き出せます。各セリフに全言語が"
                            + "並び、問題もすべて載ります。エンジン用アドオンは独自の形式も提供できます。")
                    .in(READY)
                .and()
                .entry(ChangeKind.NEW, "agent-tools")
                    .title("Agent tools")
                    .title("de", "Agenten-Werkzeuge")
                    .title("ja", "エージェント用ツール")
                    .text("Agents connected to Parison can read your scenes with their problems, add steps, "
                            + "take steps out and move them. They never change a scene that changed since they read "
                            + "it.")
                    .text("de", "Verbundene Agenten können deine Szenen samt Problemen lesen, Schritte hinzufügen, "
                            + "herausnehmen und verschieben. Eine Szene, die sich seit dem Lesen änderte, fassen sie "
                            + "nicht an.")
                    .text("ja", "Parison に接続したエージェントは、シーンと問題を読み、ステップを追加・削除・移動できます。"
                            + "読んだあとに変更されたシーンには手を出しません。")
                    .in(READY);
    }
}
