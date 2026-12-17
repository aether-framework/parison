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

package de.splatgames.parison.map;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.release.ChangeKind;
import org.jetbrains.annotations.NotNull;

/**
 * What the Map module brings, told as a story: the areas its changes belong to, the screenshots, frames and clip
 * that show them, and the releases.
 *
 * <p>The pictures are recorded from a demo project of generated tiles by the shell's release media recorder, in
 * English, German and Japanese and in both themes; their files lie in {@code META-INF/parison/screenshots/} and
 * {@code META-INF/parison/clips/}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapReleases {

    /**
     * The area of painting and selecting tiles.
     */
    @NotNull
    static final String PAINTING = "painting";

    /**
     * The area of objects.
     */
    @NotNull
    static final String OBJECTS = "objects";

    /**
     * The area of tilesets and their tiles.
     */
    @NotNull
    static final String TILESETS = "tilesets";

    /**
     * The area of layers and of how a person looks at a map.
     */
    @NotNull
    static final String LAYERS = "layers";

    /**
     * The area of Tiled's files.
     */
    @NotNull
    static final String FILES = "files";

    /**
     * The area of what connected agents do on maps.
     */
    @NotNull
    static final String AGENTS = "agents";

    /**
     * Not instantiated.
     */
    private MapReleases() {
    }

    /**
     * Declares the areas, the pictures and the releases.
     *
     * @param module the module's specification
     */
    static void declare(@NotNull final ModuleSpec module) {
        areas(module);
        pictures(module);
        release010(module);
    }

    /**
     * Declares the areas of the module's work.
     *
     * @param module the module's specification
     */
    private static void areas(@NotNull final ModuleSpec module) {
        module.area(PAINTING).name("Painting").name("de", "Malen").name("ja", "描画");
        module.area(OBJECTS).name("Objects").name("de", "Objekte").name("ja", "オブジェクト");
        module.area(TILESETS).name("Tilesets").name("de", "Tilesets").name("ja", "タイルセット");
        module.area(LAYERS).name("Layers and views").name("de", "Ebenen und Ansichten").name("ja", "レイヤーと表示");
        module.area(FILES).name("Tiled's files").name("de", "Dateien von Tiled").name("ja", "Tiled のファイル");
        module.area(AGENTS).name("Agents").name("de", "Agenten").name("ja", "エージェント");
    }

    /**
     * Declares the screenshots, the frames of placing an object and the clip of a tile's animation.
     *
     * @param module the module's specification
     */
    private static void pictures(@NotNull final ModuleSpec module) {
        module.screenshot("paint-selection")
                .alt("The harbor map with three areas of grass and path selected at once")
                .alt("de", "Die Hafenkarte mit drei gleichzeitig ausgewählten Bereichen aus Gras und Weg")
                .alt("ja", "草と道の3つの範囲を同時に選択した港のマップ")
                .dark().languages("de", "ja");
        module.screenshot("place-object-1")
                .alt("The Layers panel with the object layer chosen")
                .alt("de", "Das Ebenen-Panel mit gewählter Objektebene")
                .alt("ja", "オブジェクトレイヤーを選んだレイヤーパネル")
                .dark().languages("de", "ja");
        module.screenshot("place-object-2")
                .alt("A rectangle object drawn on the harbor map")
                .alt("de", "Ein Rechteckobjekt, auf die Hafenkarte gezeichnet")
                .alt("ja", "港のマップに描いた長方形のオブジェクト")
                .dark().languages("de", "ja");
        module.screenshot("place-object-3")
                .alt("The rectangle turned by its handle, its values in the Inspector")
                .alt("de", "Das Rechteck, am Griff gedreht, seine Werte im Inspektor")
                .alt("ja", "ハンドルで回転した長方形と、インスペクターの値")
                .dark().languages("de", "ja");
        module.screenshot("layers-panel")
                .alt("The Layers panel with a folded-open group, a hidden layer and the opacity of the active layer")
                .alt("de", "Das Ebenen-Panel mit aufgeklappter Gruppe, einer ausgeblendeten Ebene und der Deckkraft "
                        + "der aktiven Ebene")
                .alt("ja", "展開したグループ、非表示のレイヤー、アクティブなレイヤーの不透明度が見えるレイヤーパネル")
                .dark().languages("de", "ja");
        module.screenshot("collision-shapes")
                .alt("The tileset editor with a tile's collision shapes, one of them selected")
                .alt("de", "Der Tileset-Editor mit den Kollisionsformen einer Kachel, eine davon ausgewählt")
                .alt("ja", "タイルの当たり判定の形を表示したタイルセットエディター（1つを選択中）")
                .dark().languages("de", "ja");
        module.screenshot("stroke-history")
                .alt("The History panel of a map listing who painted what, one stroke shown on the map")
                .alt("de", "Das Verlauf-Panel einer Karte mit der Liste, wer was gemalt hat, ein Strich auf der Karte "
                        + "gezeigt")
                .alt("ja", "誰が何を描いたかを一覧にしたマップの履歴パネルと、マップ上に示した1つのストローク")
                .dark().languages("de", "ja");
        module.frames("place-object")
                .frame("place-object-1").caption("Choose the object layer").caption("de", "Wähle die Objektebene")
                        .caption("ja", "オブジェクトレイヤーを選ぶ").and()
                .frame("place-object-2").caption("Drag out a rectangle").caption("de", "Zieh ein Rechteck auf")
                        .caption("ja", "ドラッグして長方形を描く").and()
                .frame("place-object-3").caption("Turn it by its handle").caption("de", "Dreh es am Griff")
                        .caption("ja", "ハンドルで回転する").and();
        module.clip("animate-tiles")
                .alt("The harbor tileset; the water tile gets two frames and plays")
                .alt("de", "Das Hafen-Tileset; die Wasserkachel bekommt zwei Bilder und spielt sie ab")
                .alt("ja", "港のタイルセット。水のタイルに2つのフレームを付けて再生する")
                .transcript("The pointer chooses the water tile, adds two water tiles from the sheet as its frames, "
                        + "and the water in the sheet starts to move.")
                .transcript("de", "Der Zeiger wählt die Wasserkachel, fügt zwei Wasserkacheln aus dem Blatt als ihre "
                        + "Bilder hinzu, und das Wasser im Blatt bewegt sich.")
                .transcript("ja", "ポインターが水のタイルを選び、シートから2つの水のタイルをフレームとして追加すると、"
                        + "シートの水が動き出します。")
                .dark().languages("de", "ja");
    }

    /**
     * Declares release 0.1.0, the module's first: painting and placing with Tiled's tools together, Tiled's own files,
     * animated tiles with collision, a history of every stroke, problems and routes that follow the map's variants,
     * and the tools of connected agents.
     *
     * @param module the module's specification
     */
    private static void release010(@NotNull final ModuleSpec module) {
        module.release("0.1.0")
                .on("2026-12-18")
                .headline("Maps in Parison, painted together")
                .headline("de", "Karten in Parison, gemeinsam gemalt")
                .headline("ja", "Parison でみんなで描くマップ")
                .lead("Paint, furnish and bring maps to life with Tiled's tools and keys, together and live, and "
                        + "open and write Tiled's own files.")
                .lead("de", "Male, richte ein und belebe Karten mit den Werkzeugen und Tasten von Tiled, gemeinsam "
                        + "und live, und öffne und schreibe die Dateien von Tiled.")
                .lead("ja", "Tiled のツールとキーで、みんなで同時にマップを描き、配置し、動かせます。Tiled のファイルを"
                        + "開いて書き出すこともできます。")
                .highlight("paint-tiles")
                    .title("Paint maps together")
                    .title("de", "Karten gemeinsam malen")
                    .title("ja", "みんなでマップを描く")
                    .text("Stamp, erase, fill and draw lines and shapes with Tiled's keys. Everyone sees strokes as "
                            + "they are painted, and each person undoes their own.")
                    .text("de", "Stempeln, radieren, füllen, Linien und Formen zeichnen, mit den Tasten von Tiled. "
                            + "Alle sehen die Striche, während sie entstehen, und jeder macht seine eigenen "
                            + "rückgängig.")
                    .text("ja", "Tiled と同じキーで、スタンプ、消しゴム、塗りつぶし、直線や図形を描けます。描いている"
                            + "ストロークは全員にすぐ見え、元に戻すのは自分の操作だけです。")
                    .illustration(MapWork.PAINT_MAPS)
                    .demo(MapWork.PAINT_PATH_DEMO)
                    .screenshot("paint-selection")
                    .in(PAINTING)
                    .forActivities(MapWork.PAINT_MAPS)
                    .opens(MapApi.MAP)
                .and()
                .highlight("objects-together")
                    .title("Objects, placed together")
                    .title("de", "Objekte, gemeinsam gesetzt")
                    .title("ja", "みんなで置くオブジェクト")
                    .text("Draw rectangles, ellipses, points and text with the object tools, then turn and resize "
                            + "them by their handles. The Inspector edits what you selected.")
                    .text("de", "Zeichne Rechtecke, Ellipsen, Punkte und Text mit den Objektwerkzeugen, dann dreh "
                            + "und skaliere sie an den Griffen. Der Inspektor ändert, was du ausgewählt hast.")
                    .text("ja", "オブジェクトツールで長方形、楕円、点、テキストを描き、ハンドルで回転やサイズ変更が"
                            + "できます。選択したものはインスペクターで編集できます。")
                    .illustration(MapWork.PLACE_OBJECTS)
                    .frames("place-object")
                    .wide()
                    .in(OBJECTS)
                    .forActivities(MapWork.PLACE_OBJECTS)
                    .opens(MapApi.MAP)
                .and()
                .highlight("animate-tiles")
                    .title("Animate tiles and give them collision")
                    .title("de", "Kacheln animieren und mit Kollision versehen")
                    .title("ja", "タイルにアニメーションと当たり判定を付ける")
                    .text("Give a tile frames in the tileset editor, and the map plays them. Collision shapes drawn "
                            + "on a tile go into every Tiled export.")
                    .text("de", "Gib einer Kachel im Tileset-Editor Bilder, und die Karte spielt sie ab. "
                            + "Kollisionsformen auf einer Kachel gehen in jeden Tiled-Export.")
                    .text("ja", "タイルセットエディターでタイルにフレームを付けると、マップで再生されます。タイルに"
                            + "描いた当たり判定は、Tiled 形式のすべての書き出しに入ります。")
                    .clip("animate-tiles")
                    .in(TILESETS)
                    .forActivities(MapWork.PAINT_MAPS)
                    .opens(MapApi.TILESET)
                .and()
                .feature(ChangeKind.NEW, "stroke-history")
                    .title("A history of every stroke")
                    .title("de", "Ein Verlauf jedes Strichs")
                    .title("ja", "すべてのストロークの履歴")
                    .text("A map's History lists who painted, erased or filled what and where. Show marks the "
                            + "cells, and Restore puts back what a stroke changed, where nobody painted since.")
                    .text("de", "Der Verlauf einer Karte zeigt, wer was wo gemalt, radiert oder gefüllt hat. Zeigen "
                            + "markiert die Zellen, und Wiederherstellen setzt zurück, was ein Strich geändert hat, wo "
                            + "seitdem niemand gemalt hat.")
                    .text("ja", "マップの「履歴」に、誰がどこに何を描いたかが表示されます。「表示」でそのセルを示し、"
                            + "「復元」でストロークが変えたセルを、その後誰も描いていない所だけ元に戻せます。")
                    .screenshot("stroke-history")
                    .in(PAINTING)
                    .forActivities(MapWork.PAINT_MAPS)
                .and()
                .feature(ChangeKind.NEW, "layer-groups")
                    .title("Layers in groups, and a view of your own")
                    .title("de", "Ebenen in Gruppen und eine eigene Ansicht")
                    .title("ja", "グループにまとめたレイヤーと、自分だけの表示")
                    .text("Fold layers into groups, lock them and set their opacity. Hiding a layer changes only your "
                            + "view, and the map keeps it for you.")
                    .text("de", "Fasse Ebenen in Gruppen zusammen, sperre sie und stell ihre Deckkraft ein. Eine "
                            + "Ebene auszublenden ändert nur deine Ansicht, und die Karte merkt sie sich.")
                    .text("ja", "レイヤーをグループにまとめ、ロックや不透明度を設定できます。レイヤーを隠しても自分の"
                            + "表示だけが変わり、マップがそれを覚えています。")
                    .screenshot("layers-panel")
                    .in(LAYERS)
                    .forDocumentTypes(MapApi.MAP)
                .and()
                .feature(ChangeKind.NEW, "collision-shapes")
                    .title("Collision shapes you can move")
                    .title("de", "Kollisionsformen, die du verschieben kannst")
                    .title("ja", "動かせる当たり判定の形")
                    .text("Click a collision shape to select it, move it pixel by pixel, resize it by its corners and "
                            + "remove it with Delete. Undo takes each step back.")
                    .text("de", "Klick eine Kollisionsform an, verschieb sie Pixel für Pixel, skaliere sie an den "
                            + "Ecken und entferne sie mit Entf. Rückgängig nimmt jeden Schritt zurück.")
                    .text("ja", "当たり判定の形をクリックで選び、1ピクセルずつ動かし、角でサイズを変え、Delete で"
                            + "削除できます。どの操作も元に戻せます。")
                    .screenshot("collision-shapes")
                    .in(TILESETS)
                    .forDocumentTypes(MapApi.TILESET)
                .and()
                .feature(ChangeKind.NEW, "tileset-from-image")
                    .title("A tileset from an image")
                    .title("de", "Ein Tileset aus einem Bild")
                    .title("ja", "画像からタイルセットを作る")
                    .text("A new tileset asks for its image and tile size, says how many tiles that makes, and cuts "
                            + "them in one step you can undo.")
                    .text("de", "Ein neues Tileset fragt nach Bild und Kachelgröße, sagt, wie viele Kacheln das "
                            + "ergibt, und schneidet sie in einem Schritt, den du rückgängig machen kannst.")
                    .text("ja", "新しいタイルセットは画像とタイルの大きさを尋ね、何枚のタイルになるかを示し、元に"
                            + "戻せる1回の操作で切り分けます。")
                    .in(TILESETS)
                    .forDocumentTypes(MapApi.TILESET)
                .and()
                .feature(ChangeKind.NEW, "map-problems")
                    .title("Problems in Needs attention")
                    .title("de", "Probleme unter Braucht Aufmerksamkeit")
                    .title("ja", "問題を「要確認」に表示")
                    .text("What a map's own checks and other modules find on a map appears in the project's Needs "
                            + "attention list, so nothing waits unseen inside a map.")
                    .text("de", "Was die Prüfungen einer Karte und andere Module auf ihr finden, steht in der Liste "
                            + "Braucht Aufmerksamkeit des Projekts, damit nichts unbemerkt wartet.")
                    .text("ja", "マップ自身のチェックや他のモジュールがマップで見つけた問題は、プロジェクトの「要確認」"
                            + "リストに表示されます。マップの中で見落とされることはありません。")
                    .in(LAYERS)
                .and()
                .feature(ChangeKind.NEW, "variant-routes")
                    .title("Routes that follow variants")
                    .title("de", "Wege, die Varianten folgen")
                    .title("ja", "バリアントに従う経路")
                    .text("Where characters can walk follows the map's variants: a lake frozen in winter can be "
                            + "crossed, a closed gate cannot.")
                    .text("de", "Wo Figuren gehen können, folgt den Varianten der Karte: Ein im Winter gefrorener See "
                            + "lässt sich überqueren, ein geschlossenes Tor nicht.")
                    .text("ja", "キャラクターが歩ける場所はマップのバリアントに従います。冬に凍った湖は渡れますが、"
                            + "閉じた門は通れません。")
                    .in(LAYERS)
                .and()
                .entry(ChangeKind.NEW, "tiled-files")
                    .title("Tiled's own files")
                    .title("de", "Die Dateien von Tiled")
                    .title("ja", "Tiled のファイル")
                    .text("Maps and tilesets are read and written as Tiled's files, also for Tiled 1.8 and 1.9, and "
                            + "so are worlds and the classes and enums of a Tiled project.")
                    .text("de", "Karten und Tilesets werden als Dateien von Tiled gelesen und geschrieben, auch für "
                            + "Tiled 1.8 und 1.9, ebenso Welten und die Klassen und Enums eines Tiled-Projekts.")
                    .text("ja", "マップとタイルセットは Tiled のファイルとして読み書きでき、Tiled 1.8 と 1.9 にも対応します。"
                            + "ワールドや Tiled プロジェクトのクラスと列挙型も同様です。")
                    .in(FILES)
                .and()
                .entry(ChangeKind.NEW, "object-tools")
                    .title("Tiled's object tools")
                    .title("de", "Die Objektwerkzeuge von Tiled")
                    .title("ja", "Tiled のオブジェクトツール")
                    .text("Place, move, resize, turn and reorder objects with Tiled's object tools and keys. Several "
                            + "objects move, paste or go as one step, which Undo takes back as one.")
                    .text("de", "Objekte setzen, verschieben, skalieren, drehen und ordnen, mit Tileds Werkzeugen "
                            + "und Tasten. Mehrere Objekte zu verschieben oder einzufügen ist ein Schritt, den "
                            + "Rückgängig als einen zurücknimmt.")
                    .text("ja", "Tiled と同じオブジェクトツールとキーで、オブジェクトを置き、移動、サイズ変更、回転、"
                            + "重なり順の変更ができます。複数のオブジェクトの移動・貼り付け・削除は 1 つの操作になり、"
                            + "元に戻すと一度に戻ります。")
                    .in(OBJECTS)
                    .forActivities(MapWork.PLACE_OBJECTS)
                .and()
                .entry(ChangeKind.NEW, "selections")
                    .title("Select with every tool")
                    .title("de", "Mit jedem Werkzeug auswählen")
                    .title("ja", "すべてのツールで選択する")
                    .text("Shift adds an area to a selection, Alt takes one away and Ctrl toggles it. The bar at the "
                            + "bottom says what click, drag and the keys do with your tool.")
                    .text("de", "Umschalt fügt einer Auswahl einen Bereich hinzu, Alt nimmt einen weg, Strg schaltet "
                            + "ihn um. Die Leiste unten sagt, was Klicken, Ziehen und die Tasten tun.")
                    .text("ja", "Shift で範囲を選択に追加、Alt で除外、Ctrl で切り替えます。下のバーに、今のツールで"
                            + "クリック・ドラッグ・各キーが何をするかが表示されます。")
                    .in(PAINTING)
                .and()
                .entry(ChangeKind.NEW, "key-sheet")
                    .title("Every key on one sheet")
                    .title("de", "Alle Tasten auf einem Blatt")
                    .title("ja", "すべてのキーを1枚に")
                    .text("Press ? to see every key of the map. The tooltips of the tool rail name each tool's key.")
                    .text("de", "Drück ?, um alle Tasten der Karte zu sehen. Die Hinweise der Werkzeugleiste nennen "
                            + "die Taste jedes Werkzeugs.")
                    .text("ja", "? を押すと、マップのすべてのキーが表示されます。ツールバーのヒントに各ツールのキーが"
                            + "表示されます。")
                    .in(PAINTING)
                .and()
                .entry(ChangeKind.NEW, "first-hint")
                    .title("How the map works")
                    .title("de", "Wie die Karte funktioniert")
                    .title("ja", "マップの使い方")
                    .text("A short card beside the tool rail says how tools, keys and the right mouse button work, "
                            + "until you put it away.")
                    .text("de", "Eine kurze Karte neben der Werkzeugleiste sagt, wie Werkzeuge, Tasten und die rechte "
                            + "Maustaste arbeiten, bis du sie weglegst.")
                    .text("ja", "ツールバーの横の小さなカードが、ツール、キー、右ボタンの使い方を、閉じるまで案内"
                            + "します。")
                    .in(PAINTING)
                .and()
                .entry(ChangeKind.NEW, "escape-steps")
                    .title("Escape, step by step")
                    .title("de", "Escape, Schritt für Schritt")
                    .title("ja", "Esc で1段ずつ戻る")
                    .text("Escape cancels a gesture under way, then clears the selection, then leaves the tool, from "
                            + "the map and from every panel.")
                    .text("de", "Escape bricht eine laufende Geste ab, hebt dann die Auswahl auf und verlässt dann das "
                            + "Werkzeug, auf der Karte und in jedem Panel.")
                    .text("ja", "Esc は、操作中のジェスチャーを取り消し、次に選択を解除し、最後にツールを終えます。"
                            + "マップでもどのパネルでも同じです。")
                    .in(PAINTING)
                .and()
                .entry(ChangeKind.NEW, "pick-a-tile")
                    .title("Painting says what is missing")
                    .title("de", "Malen sagt, was fehlt")
                    .title("ja", "描けないときは足りないものを教えてくれる")
                    .text("Painting without a tile says to pick one first, in a tileset or with Alt and a click on "
                            + "the map.")
                    .text("de", "Malen ohne Kachel sagt, dass du zuerst eine wählst, in einem Tileset oder mit Alt "
                            + "und einem Klick auf die Karte.")
                    .text("ja", "タイルを選ばずに描こうとすると、タイルセットで選ぶか、Alt を押してマップをクリック"
                            + "するよう案内します。")
                    .in(PAINTING)
                .and()
                .entry(ChangeKind.NEW, "saved-views")
                    .title("Saved views and overlays")
                    .title("de", "Gespeicherte Ansichten und Überlagerungen")
                    .title("ja", "保存した表示とオーバーレイ")
                    .text("Save how you look at a map, and turn on overlays such as the chunk grid. Your choices stay "
                            + "with you.")
                    .text("de", "Speichere, wie du auf eine Karte schaust, und schalte Überlagerungen wie das "
                            + "Chunk-Raster ein. Deine Wahl bleibt bei dir.")
                    .text("ja", "マップの見方を保存し、チャンクグリッドなどのオーバーレイをオンにできます。選んだ"
                            + "設定は自分の分だけ保たれます。")
                    .in(LAYERS)
                .and()
                .entry(ChangeKind.NEW, "nothing-lost")
                    .title("Your strokes are kept")
                    .title("de", "Deine Striche bleiben erhalten")
                    .title("ja", "ストロークは失われない")
                    .text("Strokes painted offline go out when the connection returns. Where your change meets "
                            + "someone else's, both are kept, or yours waits for your decision.")
                    .text("de", "Offline gemalte Striche gehen raus, sobald die Verbindung zurück ist. Trifft deine "
                            + "Änderung auf die eines anderen, bleiben beide, oder deine wartet auf deine "
                            + "Entscheidung.")
                    .text("ja", "オフラインで描いたストロークは、接続が戻ると送られます。他の人の変更とぶつかったときは、"
                            + "両方が残るか、あなたの変更があなたの判断を待ちます。")
                    .in(PAINTING)
                .and()
                .entry(ChangeKind.NEW, "locked-layers")
                    .title("When a layer gets locked")
                    .title("de", "Wenn eine Ebene gesperrt wird")
                    .title("ja", "レイヤーがロックされたとき")
                    .text("When someone locks a layer while you paint on it or move its objects, nothing you did is "
                            + "lost: it waits for your decision.")
                    .text("de", "Sperrt jemand eine Ebene, während du darauf malst oder ihre Objekte verschiebst, geht "
                            + "nichts verloren: Es wartet auf deine Entscheidung.")
                    .text("ja", "描画中やオブジェクトの移動中に誰かがそのレイヤーをロックしても、作業は失われず、"
                            + "あなたの判断を待ちます。")
                    .in(LAYERS)
                .and()
                .entry(ChangeKind.NEW, "second-tab")
                    .title("A second tab reads along")
                    .title("de", "Ein zweiter Tab liest mit")
                    .title("ja", "2つ目のタブは閲覧のみ")
                    .text("A second tab of the same map reads along; Edit here takes over without losing anything.")
                    .text("de", "Ein zweiter Tab derselben Karte liest mit; Hier bearbeiten übernimmt, ohne etwas zu "
                            + "verlieren.")
                    .text("ja", "同じマップの2つ目のタブは閲覧のみになり、「ここで編集」で何も失わずに引き継げます。")
                    .in(LAYERS)
                .and()
                .entry(ChangeKind.NEW, "layers-in-use")
                    .title("Layers in use are kept")
                    .title("de", "Verwendete Ebenen bleiben erhalten")
                    .title("ja", "使用中のレイヤーは残ります")
                    .text("Deleting a layer that holds a place another document refers to names those documents, "
                            + "and the layer stays with everything on it.")
                    .text("de", "Löschst du eine Ebene mit einem Ort, auf den ein anderes Dokument verweist, nennt "
                            + "Parison diese Dokumente, und die Ebene bleibt mit allem darauf.")
                    .text("ja", "他のドキュメントが参照している場所を含むレイヤーを削除しようとすると、参照元の"
                            + "ドキュメントが表示され、レイヤーは中身ごと残ります。")
                    .in(LAYERS)
                .and()
                .entry(ChangeKind.NEW, "for-other-modules")
                    .title("Maps other modules build on")
                    .title("de", "Karten, auf denen andere Module aufbauen")
                    .title("ja", "他のモジュールが活用するマップ")
                    .text("Other modules add object kinds, tile data, layer roles and checks, draw characters on the "
                            + "map at their feet, and read a map's properties as fields.")
                    .text("de", "Andere Module ergänzen Objektarten, Kacheldaten, Ebenenrollen und Prüfungen, "
                            + "zeichnen Figuren an ihren Füßen auf die Karte und lesen die Eigenschaften einer Karte "
                            + "als Felder.")
                    .text("ja", "他のモジュールは、オブジェクトの種類、タイルのデータ、レイヤーの役割、チェックを追加し、"
                            + "キャラクターを足元を基準にマップに描き、マップのプロパティをフィールドとして読めます。")
                    .in(LAYERS)
                .and()
                .entry(ChangeKind.NEW, "agent-tools")
                    .title("Agent tools")
                    .title("de", "Agenten-Werkzeuge")
                    .title("ja", "エージェント用ツール")
                    .text("Agents can read maps, cells and objects, paint and erase cells, add, change and remove "
                            + "objects and layers, find a route and list a map's problems.")
                    .text("de", "Agenten können Karten, Zellen und Objekte lesen, Zellen malen und löschen, Objekte "
                            + "und Ebenen anlegen, ändern und entfernen, einen Weg finden und die Probleme einer "
                            + "Karte auflisten.")
                    .text("ja", "エージェントは、マップ・セル・オブジェクトを読み、セルを塗ったり消したりし、オブジェクトと"
                            + "レイヤーの追加・変更・削除、経路の検索、マップの問題の一覧ができます。")
                    .in(AGENTS)
                .and()
                .entry(ChangeKind.NEW, "agent-ghosts")
                    .title("Suggestions as ghosts")
                    .title("de", "Vorschläge als Geister")
                    .title("ja", "ゴーストとしての提案")
                    .text("An agent's suggestions appear on the map as see-through ghosts. You review them there "
                            + "before they become part of the map.")
                    .text("de", "Die Vorschläge eines Agenten erscheinen auf der Karte als durchsichtige Geister. Du "
                            + "prüfst sie dort, bevor sie Teil der Karte werden.")
                    .text("ja", "エージェントの提案は、マップ上に透明なゴーストとして表示されます。マップに反映される"
                            + "前にそこで確認できます。")
                    .in(AGENTS)
                .and()
                .entry(ChangeKind.NEW, "agent-layers")
                    .title("Layers an agent removes come back")
                    .title("de", "Von Agenten entfernte Ebenen kommen zurück")
                    .title("ja", "エージェントが消したレイヤーは戻せる")
                    .text("A layer an agent removes takes its cells and objects along, and undoing the agent's work "
                            + "brings them back. Locked layers keep what a person set.")
                    .text("de", "Eine Ebene, die ein Agent entfernt, nimmt ihre Zellen und Objekte mit, und das "
                            + "Rückgängigmachen seiner Arbeit bringt sie zurück. Gesperrte Ebenen behalten, was ein "
                            + "Mensch gesetzt hat.")
                    .text("ja", "エージェントが削除したレイヤーはセルとオブジェクトごと消えますが、エージェントの作業を"
                            + "元に戻すとすべて戻ります。ロックされたレイヤーは、人が設定した内容を保ちます。")
                    .in(AGENTS);
    }
}
