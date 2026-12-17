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

package de.splatgames.parison.examples.release;

import static de.splatgames.parison.examples.tilemap.TilemapModule.MAP;

import de.splatgames.parison.examples.tilemap.TilemapModule;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonPlace;
import de.splatgames.parison.module.api.media.ScreenshotSpec;
import de.splatgames.parison.module.api.release.ChangeKind;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import de.splatgames.parison.module.api.release.ReleaseEntrySpec;
import de.splatgames.parison.module.api.release.ReleaseNotesSpec;
import de.splatgames.parison.module.api.release.ReleaseSpec;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ReleaseCheck;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for release notes: {@link ReleaseNotesSpec}, {@link ReleaseSpec}, {@link ReleaseEntrySpec},
 * {@link ScreenshotSpec}, {@link ParisonPlace} and {@link ReleaseCheck}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReleaseExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private ReleaseExamples() {
    }

    /**
     * Declares the map editor's feature release: a highlight for the people who place objects, with its picture and
     * its place, and a fix for everyone who works on maps.
     *
     * @param module the specification to declare into; it must declare the map, the activity {@code place-objects},
     *               the illustration {@code place-objects} and the screenshot {@code place-many} as well
     */
    public static void declareRelease(@NotNull final ModuleSpec module) {
        // @start region="declareRelease"
        module.release("1.0.0")
                .on("2026-11-28")
                .highlight("place-many")
                    .title("Place an object on several tiles at once")
                    .title("de", "Ein Objekt auf mehrere Kacheln auf einmal setzen")
                    .title("ja", "複数のタイルにオブジェクトをまとめて配置")
                    .text("Hold Shift and click the tiles; the object lands on each of them.")
                    .text("de", "Halte die Umschalttaste gedrückt und klicke die Kacheln an; das Objekt landet auf "
                            + "jeder davon.")
                    .text("ja", "Shift を押しながらタイルをクリックすると、それぞれにオブジェクトが置かれます。")
                    .illustration("place-objects")
                    .screenshot("place-many")
                    .forActivities("place-objects")
                    .opens(MAP)
                .and()
                .entry(ChangeKind.FIXED, "undo-after-resize")
                    .text("Undo after resizing a map restores the tiles at its edge.")
                    .text("de", "Rückgängig nach dem Ändern der Kartengröße stellt die Kacheln am Rand wieder her.")
                    .text("ja", "マップのサイズ変更後に元に戻すと、端のタイルも元に戻ります。")
                    .forDocumentTypes(MAP);
        // @end
    }

    /**
     * Declares an earlier patch release of the map editor, which has entries only.
     *
     * @param module the specification to declare into; it must declare the activity {@code place-objects}
     */
    public static void declarePatchRelease(@NotNull final ModuleSpec module) {
        // @start region="declarePatchRelease"
        module.release("0.9.1")
                .entry(ChangeKind.FIXED, "spawn-on-hidden-layer")
                    .text("Spawn points no longer land on hidden layers.")
                    .text("de", "Spawnpunkte landen nicht mehr auf ausgeblendeten Ebenen.")
                    .text("ja", "スポーン地点が非表示のレイヤーに置かれなくなりました。")
                    .forActivities("place-objects");
        // @end
    }

    /**
     * Declares the map editor's screenshot of placing an object on several tiles, in the dark theme and in German as
     * well.
     *
     * @param module the specification to declare into
     */
    public static void declareScreenshot(@NotNull final ModuleSpec module) {
        // @start region="declareScreenshot"
        module.screenshot("place-many")
                .alt("The map editor with one barrel placed on three tiles")
                .alt("de", "Der Karteneditor mit einem Fass auf drei Kacheln")
                .alt("ja", "3つのタイルに同じ樽を置いたマップエディター")
                .dark()
                .languages("de");
        // @end
    }

    /**
     * Declares the dialogue editor's release whose export changed: administrators update their engine's import, and
     * everyone reads that a state was renamed.
     *
     * @param module the specification to declare into; it must declare the activity {@code write-dialogue}
     */
    public static void declareActionNeeded(@NotNull final ModuleSpec module) {
        // @start region="declareActionNeeded"
        module.release("1.0.0")
                .entry(ChangeKind.ACTION_NEEDED, "yaml-choices")
                    .text("YAML exports write the choices of a line as a list below it. Update the engine's import.")
                    .text("de", "YAML-Exporte schreiben die Antworten einer Zeile als Liste darunter. Passe den "
                            + "Import der Engine an.")
                    .text("ja", "YAML の書き出しでは、行の選択肢がその下にリストとして書かれます。エンジンの読み込みを更新してください。")
                    .forAdministrators()
                    .forActivities("write-dialogue")
                    .documentation("https://docs.example.com/dialogue/yaml-choices")
                .and()
                .entry(ChangeKind.CHANGED, "unchecked-lines")
                    .text("Lines that were called Draft are called Unchecked now.")
                    .text("de", "Zeilen, die Entwurf hießen, heißen jetzt Ungeprüft.")
                    .text("ja", "「下書き」だった行は「未確認」と呼ばれるようになりました。")
                    .forEveryone();
        // @end
    }

    /**
     * Declares the dialogue editor's earlier release, whose changes live on Parison's own pages: the project's
     * languages for the writers, and the server's page of modules for its administrators.
     *
     * @param module the specification to declare into; it must declare the activity {@code write-dialogue}
     */
    public static void declareParisonPlaces(@NotNull final ModuleSpec module) {
        // @start region="opensParisonPlace"
        module.release("0.9.0")
                .entry(ChangeKind.NEW, "line-languages")
                    .text("Each line has a column per project language. Add a language to the project and its "
                            + "column appears.")
                    .text("de", "Jede Zeile hat eine Spalte pro Projektsprache. Füge dem Projekt eine Sprache hinzu, "
                            + "und ihre Spalte erscheint.")
                    .text("ja", "各セリフには、プロジェクトの言語ごとに列があります。言語を追加すると、その列が表示されます。")
                    .forActivities("write-dialogue")
                    .opens(ParisonPlace.PROJECT_LANGUAGES)
                .and()
                .entry(ChangeKind.NEW, "export-notes")
                    .text("Server, Modules lists what each update of the dialogue editor changed in its export.")
                    .text("de", "Server, Module zeigt, was jedes Update des Dialogeditors an seinem Export geändert "
                            + "hat.")
                    .text("ja", "「サーバー」の「モジュール」に、ダイアログエディターの更新ごとの書き出しの変更が表示されます。")
                    .forAdministrators()
                    .opens(ParisonPlace.SERVER_MODULES);
        // @end
    }

    /**
     * Declares the map editor's areas: Painting, by which the changelog groups changes.
     *
     * @param module the specification to declare into
     */
    public static void declareArea(@NotNull final ModuleSpec module) {
        // @start region="declareArea"
        module.area("painting").name("Painting").name("de", "Malen").name("ja", "描画");
        // @end
    }

    /**
     * Declares the map editor's clip of a tile's animation, in the dark theme and in German as well.
     *
     * @param module the specification to declare into
     */
    public static void declareClip(@NotNull final ModuleSpec module) {
        // @start region="declareClip"
        module.clip("animate-tiles")
                .alt("The beach tileset; a water tile gets two frames and plays")
                .alt("de", "Das Strand-Tileset; eine Wasserkachel bekommt zwei Bilder und spielt sie ab")
                .transcript("The pointer chooses the water tile, adds tiles 98 and 99 as frames of 100 ms and presses "
                        + "Play; the water in the sheet moves.")
                .transcript("de", "Der Zeiger wählt die Wasserkachel, fügt die Kacheln 98 und 99 als Bilder zu je "
                        + "100 ms hinzu und drückt Abspielen; das Wasser im Blatt bewegt sich.")
                .dark()
                .languages("de");
        // @end
    }

    /**
     * Declares the map editor's frames of placing an object, and the feature that shows them across the page.
     *
     * @param module the specification to declare into
     */
    public static void declareFrames(@NotNull final ModuleSpec module) {
        // @start region="declareFrames"
        module.screenshot("place-object-1").alt("The Layers panel with the object layer chosen");
        module.screenshot("place-object-2").alt("A rectangle drawn on the object layer of the inn");
        module.frames("place-object")
                .frame("place-object-1").caption("Choose the object layer").caption("de", "Wähle die Objektebene").and()
                .frame("place-object-2").caption("Drag out a rectangle").caption("de", "Ziehe ein Rechteck auf").and();
        module.release("1.2.0")
                .feature(ChangeKind.NEW, "place-objects")
                    .title("Objects, placed together")
                    .text("Place doors, spots and areas with the object tools, and move several as one.")
                    .frames("place-object")
                    .wide();
        // @end
    }

    /**
     * Declares the map editor's release told as a story: headline and lead, a highlight, a feature with a clip, a
     * titled entry in the grid and a fix.
     *
     * @param module the specification to declare into; it must declare the illustration {@code paint-maps}, the
     *               areas {@code painting} and {@code tilesets} and the clip {@code animate-tiles} as well
     */
    public static void declareReleaseStory(@NotNull final ModuleSpec module) {
        // @start region="declareReleaseStory"
        module.release("1.2.0")
                .on("2026-12-12")
                .headline("Maps you paint and furnish together")
                .headline("de", "Karten, die ihr zusammen malt und einrichtet")
                .lead("Every tool of Tiled works on the map now, and objects move as a group.")
                .lead("de", "Jedes Werkzeug von Tiled arbeitet jetzt auf der Karte, und Objekte bewegen sich als "
                        + "Gruppe.")
                .highlight("paint-tools")
                    .title("Paint with every tool")
                    .title("de", "Mit jedem Werkzeug malen")
                    .text("Stamp, erase, fill and draw lines and shapes with Tiled's keys.")
                    .text("de", "Stempeln, radieren, füllen, Linien und Formen zeichnen, mit den Tasten von Tiled.")
                    .illustration("paint-maps")
                    .in("painting")
                .and()
                .feature(ChangeKind.NEW, "animate-tiles")
                    .title("Animate tiles")
                    .title("de", "Kacheln animieren")
                    .text("Give a tile frames, and the map plays it as the game will.")
                    .text("de", "Gib einer Kachel Bilder, und die Karte spielt sie ab wie das Spiel.")
                    .clip("animate-tiles")
                    .in("tilesets")
                .and()
                .entry(ChangeKind.NEW, "random-mode")
                    .title("Random mode")
                    .title("de", "Zufallsmodus")
                    .text("The stamp picks among the selected tiles by their probability.")
                    .text("de", "Der Stempel wählt unter den ausgewählten Kacheln nach ihrer Wahrscheinlichkeit.")
                    .in("painting")
                .and()
                .entry(ChangeKind.FIXED, "undo-paste")
                    .text("Undo after pasting objects takes back the paste alone.")
                    .text("de", "Rückgängig nach dem Einfügen von Objekten nimmt nur das Einfügen zurück.");
        // @end
    }

    /**
     * Checks the map editor's releases strictly and asks what a painter reads.
     *
     * @return the highlights and entries that concern a person who paints maps
     */
    @NotNull
    public static List<ReleaseEntry> testReleases() {
        // @start region="testReleases"
        final ReleaseCheck releases = ModuleTester.of(TilemapModule.class).releases()
                .assertTranslated("de", "ja");
        final List<ReleaseEntry> forPainters = releases.concerning("paint-maps");
        // @end
        return forPainters;
    }
}
