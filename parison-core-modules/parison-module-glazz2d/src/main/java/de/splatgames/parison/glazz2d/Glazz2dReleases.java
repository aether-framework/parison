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

package de.splatgames.parison.glazz2d;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.release.ChangeKind;
import org.jetbrains.annotations.NotNull;

/**
 * The release notes of the Glazz2D module: what it brings to the maps of a project inside Parison, told as a story.
 *
 * <p>The notes show what the module does in Parison, its tile masks, its collision and its exports, and never a game:
 * the pictures are recorded from a demo project of generated tiles by the shell's release media recorder, in English,
 * German and Japanese and in both themes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Glazz2dReleases {

    /**
     * The area of collision.
     */
    @NotNull
    static final String COLLISION = "collision";

    /**
     * The area of what reaches the engine.
     */
    @NotNull
    static final String EXPORT = "export";

    /**
     * The area of previews on the map.
     */
    @NotNull
    static final String PREVIEW = "preview";

    /**
     * The area of characters.
     */
    @NotNull
    static final String CHARACTERS = "characters";

    /**
     * The area of the world's calendar and weather.
     */
    @NotNull
    static final String WORLD = "world";

    /**
     * Not instantiated.
     */
    private Glazz2dReleases() {
    }

    /**
     * Declares the areas, the screenshots and the releases, newest first.
     *
     * @param module the module's specification
     */
    static void declare(@NotNull final ModuleSpec module) {
        module.area(COLLISION).name("Collision").name("de", "Kollision").name("ja", "当たり判定");
        module.area(EXPORT).name("For the engine").name("de", "Für die Engine").name("ja", "エンジン向け");
        module.area(PREVIEW).name("Previews on the map").name("de", "Vorschau auf der Karte")
                .name("ja", "マップ上のプレビュー");
        module.area(CHARACTERS).name("Characters").name("de", "Figuren").name("ja", "キャラクター");
        module.area(WORLD).name("Calendar and weather").name("de", "Kalender und Wetter").name("ja", "暦と天気");
        module.screenshot("mask-panel")
                .alt("The tileset editor with a tile enlarged and its solid pixels painted over it")
                .alt("de", "Der Tileset-Editor mit einer vergrößerten Kachel und ihren festen Pixeln darüber gemalt")
                .alt("ja", "拡大したタイルの上に当たり判定のピクセルを塗ったタイルセットエディター")
                .dark().languages("de", "ja");
        module.screenshot("light-preview")
                .alt("The harbor map in the evening light, with rain falling over it")
                .alt("de", "Die Hafenkarte im Abendlicht, mit fallendem Regen")
                .alt("ja", "夕方の光の中、雨が降る港のマップ")
                .dark().languages("de", "ja");
        module.screenshot("export-profile")
                .alt("The project's export with the Glazz2D formats chosen for maps and tilesets")
                .alt("de", "Der Export des Projekts mit den Glazz2D-Formaten für Karten und Tilesets")
                .alt("ja", "マップとタイルセットに Glazz2D の形式を選んだプロジェクトの書き出し")
                .dark().languages("de", "ja");
        module.release("0.1.0")
                .on("2026-12-18")
                .headline("Your maps, characters and scenes, ready for Glazz2D")
                .headline("de", "Deine Karten, Figuren und Szenen, bereit für Glazz2D")
                .headline("ja", "Glazz2D 向けに整ったマップ、キャラクター、シーン")
                .lead("Glazz2D reads your maps, characters, calendar and scenes as you make them in Parison. This "
                        + "module adds what the engine needs, checks it and exports it.")
                .lead("de", "Glazz2D liest deine Karten, Figuren, deinen Kalender und deine Szenen so, wie du sie in "
                        + "Parison machst. Dieses Modul ergänzt, was die Engine braucht, prüft es und exportiert es.")
                .lead("ja", "Glazz2D は、Parison で作ったマップ、キャラクター、暦、シーンを読み込みます。この"
                        + "モジュールがエンジンに必要なものを加え、確認して書き出します。")
                .highlight("tile-masks")
                    .title("Paint a tile's collision mask")
                    .title("de", "Die Kollisionsmaske einer Kachel malen")
                    .title("ja", "タイルの当たり判定マスクを塗る")
                    .text("In the tileset editor, paint the solid pixels of a tile, choose its kind of ground, and "
                            + "fill, clear or invert it; a drag is one undo step.")
                    .text("de", "Mal im Tileset-Editor die festen Pixel einer Kachel, wähl ihre Bodenart, und fülle, "
                            + "leere oder kehre sie um; ein Ziehen ist ein Schritt zum Rückgängigmachen.")
                    .text("ja", "タイルセットエディターでタイルの当たり判定のピクセルを塗り、地面の種類を選び、塗りつぶし"
                            + "・消去・反転ができます。1回のドラッグは1回で元に戻せます。")
                    .screenshot("mask-panel")
                    .in(COLLISION)
                .and()
                .highlight("world-export")
                    .title("Export the world the engine reads")
                    .title("de", "Die Welt exportieren, die die Engine liest")
                    .title("ja", "エンジンが読むワールドを書き出す")
                    .text("Choose the Glazz2D formats in the project's export: maps become a world of 64-tile chunks "
                            + "with collision bits, and masks go beside each tileset.")
                    .text("de", "Wähl im Export des Projekts die Glazz2D-Formate: Karten werden eine Welt aus Chunks "
                            + "von 64 Kacheln mit Kollisionsbits, Masken kommen neben jedes Tileset.")
                    .text("ja", "プロジェクトの書き出しで Glazz2D の形式を選ぶと、マップは当たり判定ビット付きの64タイル"
                            + "単位のチャンクのワールドになり、マスクは各タイルセットの隣に置かれます。")
                    .screenshot("export-profile")
                    .in(EXPORT)
                .and()
                .feature(ChangeKind.NEW, "collision-pixels")
                    .title("Collision, pixel by pixel")
                    .title("de", "Kollision, Pixel für Pixel")
                    .title("ja", "ピクセル単位の当たり判定")
                    .text("Rectangles and painted data layers with the collision role make pixels solid, and routes "
                            + "follow where a person's feet fit.")
                    .text("de", "Rechtecke und gemalte Datenebenen mit der Rolle Kollision machen Pixel fest, und Wege "
                            + "folgen dem, wo die Füße einer Figur passen.")
                    .text("ja", "当たり判定の役割を持つ長方形と塗ったデータレイヤーがピクセルを固くし、ルートは人物の"
                            + "足が通れる所をたどります。")
                    .in(COLLISION)
                .and()
                .entry(ChangeKind.NEW, "layer-roles")
                    .title("Layers by their meaning")
                    .title("de", "Ebenen nach ihrer Bedeutung")
                    .title("ja", "意味で見分けるレイヤー")
                    .text("Collision, sorting, lights, ambient life and seasons are roles of layers, recognized by the "
                            + "names Tiled shows, so files keep their names.")
                    .text("de", "Kollision, Sortierung, Licht, Umgebungsleben und Jahreszeiten sind Rollen von "
                            + "Ebenen, erkannt an den Namen in Tiled, sodass Dateien ihre Namen behalten.")
                    .text("ja", "当たり判定、並び順、光、環境の生き物、季節はレイヤーの役割で、Tiled の名前から認識"
                            + "されるため、ファイルの名前はそのままです。")
                    .in(COLLISION)
                .and()
                .entry(ChangeKind.NEW, "contract-checks")
                    .title("The map contract, checked")
                    .title("de", "Der Kartenvertrag, geprüft")
                    .title("ja", "マップ仕様のチェック")
                    .text("The map's checks name what the engine's contract asks and a map breaks, with the place to "
                            + "fix it.")
                    .text("de", "Die Prüfungen der Karte nennen, was der Vertrag der Engine verlangt und eine Karte "
                            + "verletzt, mit der Stelle zum Beheben.")
                    .text("ja", "マップのチェックが、エンジンの仕様が求めることとマップが満たしていない点を、直す場所"
                            + "とともに示します。")
                    .in(EXPORT)
                .and()
                .entry(ChangeKind.NEW, "mask-files")
                    .title("Masks beside each tileset")
                    .title("de", "Masken neben jedem Tileset")
                    .title("ja", "タイルセットの隣のマスク")
                    .text("The format Glazz2D collision masks writes a tileset's masks beside its TSX file and reads "
                            + "them back.")
                    .text("de", "Das Format Glazz2D-Kollisionsmasken schreibt die Masken eines Tilesets neben seine "
                            + "TSX-Datei und liest sie wieder ein.")
                    .text("ja", "「Glazz2D 当たり判定マスク」形式は、タイルセットのマスクを TSX ファイルの隣に書き出し、"
                            + "読み戻します。")
                    .in(EXPORT)
                .and()
                .entry(ChangeKind.NEW, "engine-files")
                    .title("The engine's data files")
                    .title("de", "Die Datendateien der Engine")
                    .title("ja", "エンジンのデータファイル")
                    .text("Seasons and weather files beside the maps are kept as documents and written back byte for "
                            + "byte on export.")
                    .text("de", "Jahreszeiten- und Wetterdateien neben den Karten bleiben als Dokumente erhalten und "
                            + "werden beim Export Byte für Byte zurückgeschrieben.")
                    .text("ja", "マップの隣にある季節と天気のファイルは文書として保たれ、書き出し時に1バイトも変えずに"
                            + "書き戻されます。")
                    .in(EXPORT)
                .and()
                .feature(ChangeKind.NEW, "light-weather")
                    .title("Light and weather over the map")
                    .title("de", "Licht und Wetter über der Karte")
                    .title("ja", "マップに重ねる光と天気")
                    .text("Choose a time of day, a season's colors and the weather, and the map shows them as the game "
                            + "would; rain stops when you ask for less motion.")
                    .text("de", "Wähl Tageszeit, Farben der Jahreszeit und Wetter, und die Karte zeigt sie wie das "
                            + "Spiel; Regen hält an, wenn du weniger Bewegung willst.")
                    .text("ja", "時刻、季節の色、天気を選ぶと、マップがゲームのように表示します。動きを減らす設定"
                            + "では雨は止まります。")
                    .screenshot("light-preview")
                    .wide()
                    .in(PREVIEW)
                .and()
                .feature(ChangeKind.NEW, "scene-export")
                    .title("Scenes for the engine")
                    .title("de", "Szenen für die Engine")
                    .title("ja", "エンジン向けのシーン")
                    .text("Export a scene as one Glazz2D file with its words in every language beside it. Where the "
                                + "engine cannot play a step, Parison says so in plain words instead of leaving it out "
                                + "quietly.")
                    .text("de", "Exportiere eine Szene als Glazz2D-Datei, mit ihren Texten in jeder Sprache "
                                + "daneben. Wo die Engine einen Schritt nicht spielen kann, sagt Parison es "
                                + "in einfachen Worten, statt ihn still wegzulassen.")
                    .text("ja", "シーンを1つの Glazz2D ファイルとして書き出せます。すべての言語のセリフが並んで付きます。"
                                + "エンジンが再生できないステップは、黙って省かずにわかりやすい言葉で知らせます。")
                    .in(EXPORT)
                .and()
                .entry(ChangeKind.NEW, "scene-picture-size")
                    .title("The engine's picture size")
                    .title("de", "Die Bildgröße der Engine")
                    .title("ja", "エンジンの画面サイズ")
                    .text("The scene settings offer the size of Glazz2D's picture, so the camera frames a scene the "
                                + "way the game shows it.")
                    .text("de", "Die Szeneneinstellungen bieten die Bildgröße von Glazz2D an, damit die Kamera eine "
                                + "Szene so einrahmt, wie das Spiel sie zeigt.")
                    .text("ja", "シーンの設定で Glazz2D の画面サイズを選べるので、カメラはゲームと同じ構図でシーンを映します。")
                    .in(EXPORT)
                .and()
                .feature(ChangeKind.NEW, "engine-values")
                    .title("How characters move and stand")
                    .title("de", "Wie Figuren sich bewegen und stehen")
                    .title("ja", "キャラクターの動き方と立ち位置")
                    .text("Give a character or an archetype its walk and run speed, its feet and its emote bubble, or "
                                + "use the engine's values. The map shows the feet and the bubble.")
                    .text("de", "Gib einer Figur oder einem Archetyp Geh- und Laufgeschwindigkeit, Füße und "
                                + "Emote-Blase, oder nimm die Werte der Engine. Die Karte zeigt Füße und Blase.")
                    .text("ja", "キャラクターやアーキタイプに歩く速さ、走る速さ、足元、感情吹き出しを設定するか、エンジンの値を使えます。マップに足元と吹き出しが表示されます。")
                    .in(CHARACTERS)
                .and()
                .feature(ChangeKind.NEW, "character-export")
                    .title("Characters for the engine")
                    .title("de", "Figuren für die Engine")
                    .title("ja", "エンジン向けのキャラクター")
                    .text("Export a character as Glazz2D reads it: its data, its sheet baked at export and its texts "
                                + "in every language.")
                    .text("de", "Exportiere eine Figur so, wie Glazz2D sie liest: ihre Daten, ihr beim Export "
                                + "gebackenes Sheet und ihre Texte in jeder Sprache.")
                    .text("ja", "キャラクターを Glazz2D が読める形で書き出せます。データ、書き出し時に焼き込むシート、すべての言語のテキストが含まれます。")
                    .in(EXPORT)
                .and()
                .feature(ChangeKind.NEW, "calendar")
                    .title("The Glazz2D calendar")
                    .title("de", "Der Glazz2D-Kalender")
                    .title("ja", "Glazz2D の暦")
                    .text("Start the world from Glazz2D's calendar: days from five in the morning to five at night, "
                                + "seven week days and four seasons of 28 days.")
                    .text("de", "Starte die Welt mit dem Kalender von Glazz2D: Tage von fünf Uhr morgens bis fünf Uhr "
                                + "nachts, sieben Wochentage und vier Jahreszeiten zu je 28 Tagen.")
                    .text("ja", "ワールドを Glazz2D の暦で始められます。一日は朝5時から深夜5時まで、曜日は7つ、季節は28日ずつの4つです。")
                    .in(WORLD)
                .and()
                .entry(ChangeKind.NEW, "light-follows-clock")
                    .title("Light that follows the clock")
                    .title("de", "Licht, das der Uhr folgt")
                    .title("ja", "時計に従う光")
                    .text("The light preview can follow the world's game clock, so the map shows the hour, the season "
                                + "and the weather the world is in.")
                    .text("de", "Die Lichtvorschau kann der Spieluhr der Welt folgen, sodass die Karte die Stunde, die "
                                + "Jahreszeit und das Wetter der Welt zeigt.")
                    .text("ja", "光のプレビューがワールドのゲーム時計に従い、マップにワールドの時刻、季節、天気が表示されます。")
                    .in(PREVIEW)
                .and()
                .entry(ChangeKind.NEW, "weather-condition")
                    .title("Weather in conditions")
                    .title("de", "Wetter in Bedingungen")
                    .title("ja", "条件の中の天気")
                    .text("Ask about the weather in a condition: clear, overcast, rain or snow.")
                    .text("de", "Frage in einer Bedingung nach dem Wetter: klar, bewölkt, Regen oder Schnee.")
                    .text("ja", "条件の中で天気を指定できます：晴れ、曇り、雨、雪。")
                    .in(WORLD)
                .and()
                .entry(ChangeKind.NEW, "rig-size")
                    .title("Sheets the engine can read")
                    .title("de", "Sheets, die die Engine lesen kann")
                    .title("ja", "エンジンが読めるシート")
                    .text("A character whose frames are not 48 by 48 pixels is not exported, and you are told why.")
                    .text("de", "Eine Figur, deren Bilder nicht 48 mal 48 Pixel groß sind, wird nicht exportiert, und "
                                + "du erfährst, warum.")
                    .text("ja", "コマが48×48ピクセルでないキャラクターは書き出されず、その理由が表示されます。")
                    .in(EXPORT)
                .and()
                .entry(ChangeKind.NEW, "rig-check")
                    .title("Rigs checked before you export")
                    .title("de", "Rigs, geprüft vor dem Export")
                    .title("ja", "書き出し前にチェックされるリグ")
                    .text("Parison points out every character whose rig has frames other than 48 by 48 pixels, or "
                            + "lacks the idle or walk animation in one of the four directions.")
                    .text("de", "Parison weist auf jede Figur hin, deren Rig Bilder anderer Größe als 48 mal 48 Pixel "
                                + "hat oder der die Animation Stehen oder Gehen in einer der vier Richtungen fehlt.")
                    .text("ja", "リグのコマが48×48ピクセルでない、または4方向のいずれかで待機か歩行のアニメーションが欠けて"
                                + "いるキャラクターを、Parison が知らせます。")
                    .in(CHARACTERS)
                .and()
                .entry(ChangeKind.NEW, "box-fit-check")
                    .title("Texts that fit the dialog box")
                    .title("de", "Texte, die ins Dialogfenster passen")
                    .title("ja", "会話ウィンドウに収まるテキスト")
                    .text("Parison points out a character's name or description that needs more lines than the "
                            + "game's dialog box shows, or uses letters its font lacks, in every language.")
                    .text("de", "Parison weist in jeder Sprache auf Name oder Beschreibung einer Figur hin, die mehr "
                                + "Zeilen braucht, als das Dialogfenster zeigt, oder Zeichen nutzt, die der Schrift "
                                + "fehlen.")
                    .text("ja", "キャラクターの名前や説明が会話ウィンドウの行数を超えるときや、フォントにない文字を"
                                + "使うときに、言語ごとに Parison が知らせます。")
                    .in(CHARACTERS)
                .and()
                .entry(ChangeKind.NEW, "agent-tools")
                    .title("Agent tools")
                    .title("de", "Agenten-Werkzeuge")
                    .title("ja", "エージェント用ツール")
                    .text("Agents can read the roles of layers, the problems in the contract, what the world export "
                                + "would write, and the world files.")
                    .text("de", "Agenten können die Rollen der Ebenen, die Probleme im Vertrag, das, was der "
                                + "Welt-Export schreiben würde, und die Welt-Dateien lesen.")
                    .text("ja", "エージェントは、レイヤーの役割、契約の問題、ワールドの書き出しで書かれる内容、ワールドのファイルを読めます。")
                    .in(EXPORT);
    }

}
