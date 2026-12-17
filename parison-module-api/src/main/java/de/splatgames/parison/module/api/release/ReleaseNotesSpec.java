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

package de.splatgames.parison.module.api.release;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.media.Clip;
import de.splatgames.parison.module.api.media.ClipSpec;
import de.splatgames.parison.module.api.media.FramesDefinition;
import de.splatgames.parison.module.api.media.FramesSpec;
import de.splatgames.parison.module.api.media.IllustrationSpec;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.media.ScreenshotSpec;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.version.SemanticVersion;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;

/**
 * Receives what changed in each release, and the pictures the news shows: the part of a declaration that a module and
 * Parison itself share.
 *
 * <p>A module declares its releases in {@link ParisonModule#define(ModuleSpec) define}, since {@link ModuleSpec} is a
 * release notes specification as well; Parison declares its own the same way, so both are checked by the same rules and
 * shown on the same pages. Parison reads the declaration from the jar, so news never needs a network, and shows each
 * person only what concerns their work:
 * {@snippet lang=java id=declareRelease :
 * module.release("1.0.0")
 *         .on("2026-11-28")
 *         .highlight("place-many")
 *             .title("Place an object on several tiles at once")
 *             .title("de", "Ein Objekt auf mehrere Kacheln auf einmal setzen")
 *             .title("ja", "複数のタイルにオブジェクトをまとめて配置")
 *             .text("Hold Shift and click the tiles; the object lands on each of them.")
 *             .text("de", "Halte die Umschalttaste gedrückt und klicke die Kacheln an; das Objekt landet auf "
 *                     + "jeder davon.")
 *             .text("ja", "Shift を押しながらタイルをクリックすると、それぞれにオブジェクトが置かれます。")
 *             .illustration("place-objects")
 *             .screenshot("place-many")
 *             .forActivities("place-objects")
 *             .opens(MAP)
 *         .and()
 *         .entry(ChangeKind.FIXED, "undo-after-resize")
 *             .text("Undo after resizing a map restores the tiles at its edge.")
 *             .text("de", "Rückgängig nach dem Ändern der Kartengröße stellt die Kacheln am Rand wieder her.")
 *             .text("ja", "マップのサイズ変更後に元に戻すと、端のタイルも元に戻ります。")
 *             .forDocumentTypes(MAP);
 * }
 *
 * <h2>What Parison does with it</h2>
 * <ul>
 *   <li>When a person enters a project after an update, Parison opens one short page with the highlights of every
 *       release they have not seen yet, of every module turned on in the project, filtered by the person's work. A
 *       release without highlights opens no page; its entries appear as a quiet line on the project's start page and
 *       in the full changelog.</li>
 *   <li>A person new on the server, or one who was introduced to a module after a release, sees nothing of the
 *       releases before: their history starts with them.</li>
 *   <li>Administrators see every release, every {@link ChangeKind#ACTION_NEEDED} entry until they mark it done, and
 *       which document types now store their data in a newer data version.</li>
 * </ul>
 *
 * <h2>Broken releases</h2>
 * A mistake in a release never stops a module from loading: unlike every other part of a declaration, a release or a
 * screenshot that breaks a rule is left out, and the server lists why among the module's warnings.
 * {@link ModuleTester#releases()} fails on the same mistakes, so a module's own build catches them first.
 *
 * <p>Instances are confined to the thread that runs the declaration; Parison implements the interface, modules do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseSpec
 * @see ReleaseNotes
 */
@ApiStatus.NonExtendable
public interface ReleaseNotesSpec {

    /**
     * Declares a release: what changed in one version, for the people it concerns.
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The version is a {@link SemanticVersion}, declared once, and is not above the version of the module itself,
     *       ignoring a {@code -SNAPSHOT} marker; a release above it would be news from the future.</li>
     *   <li>A release has at most {@value ReleaseDefinition#MAX_HIGHLIGHTS} highlights and at most
     *       {@value ReleaseDefinition#MAX_ENTRIES} further entries, and at least one of either.</li>
     *   <li>A patch release, one whose patch number is not zero, has no highlights, so a patch never opens the page
     *       of news.</li>
     *   <li>At most {@value ReleaseDefinition#MAX_RELEASES} releases are kept, the newest; older ones belong in the
     *       module's repository.</li>
     * </ul>
     *
     * @param version the version, for example {@code 1.1.0}
     * @return the specification of the release, to declare its date, highlights and entries
     * @throws NullPointerException if {@code version} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    ReleaseSpec release(@NotNull final String version);

    /**
     * Declares a screenshot: a picture of the interface in the jar that a highlight can show.
     *
     * <p>A screenshot shows what an illustration cannot: the real place where the feature lives. It is the file
     * {@code META-INF/parison/screenshots/<name>.png} or {@code <name>.webp} in the jar, with optional variants for
     * the dark theme and for languages, because text in a picture is never translated. Every screenshot needs an
     * alternative text, which people who cannot see it read instead:
     * {@snippet lang=java id=declareScreenshot :
     * module.screenshot("place-many")
     *         .alt("The map editor with one barrel placed on three tiles")
     *         .alt("de", "Der Karteneditor mit einem Fass auf drei Kacheln")
     *         .alt("ja", "3つのタイルに同じ樽を置いたマップエディター")
     *         .dark()
     *         .languages("de");
     * }
     * {@link ScreenshotSpec} lists the variants and their file names, {@link Screenshot} the rules for the files. Where
     * a highlight has no screenshot whose files passed the check, Parison shows its illustration instead.
     *
     * @param name the name of the screenshot, for example {@code paint-bucket}; lower-case letters, digits and single
     *             inner hyphens, starting with a letter, unique in the module
     * @return the specification of the screenshot, to declare its alternative text and its variants
     * @throws NullPointerException if {@code name} is {@code null}
     * @see ReleaseEntrySpec#screenshot(String)
     */
    @NotNull
    @CheckReturnValue
    ScreenshotSpec screenshot(@NotNull final String name);

    /**
     * Declares a clip: a short silent video of the interface in the jar that a highlight or a feature can play.
     *
     * <p>A clip shows what a still cannot: a gesture at work, such as painting a path or a tile's animation playing.
     * Its files are {@code META-INF/parison/clips/<name>.webm} or {@code <name>.mp4} with a poster
     * {@code <name>.poster.png} or {@code <name>.poster.webp}, and variants for the dark theme and for languages like
     * a screenshot's. Every clip needs an alternative text and a transcript, which people who cannot see it read
     * instead:
     * {@snippet lang=java id=declareClip :
     * module.clip("animate-tiles")
     *         .alt("The beach tileset; a water tile gets two frames and plays")
     *         .alt("de", "Das Strand-Tileset; eine Wasserkachel bekommt zwei Bilder und spielt sie ab")
     *         .transcript("The pointer chooses the water tile, adds tiles 98 and 99 as frames of 100 ms and presses "
     *                 + "Play; the water in the sheet moves.")
     *         .transcript("de", "Der Zeiger wählt die Wasserkachel, fügt die Kacheln 98 und 99 als Bilder zu je "
     *                 + "100 ms hinzu und drückt Abspielen; das Wasser im Blatt bewegt sich.")
     *         .dark()
     *         .languages("de");
     * }
     * {@link ClipSpec} lists the variants and their file names, {@link Clip} the rules for the files. Where a clip's
     * files do not pass the check, Parison shows the entry's frames, screenshot or illustration instead.
     *
     * @param name the name of the clip, for example {@code animate-tiles}; lower-case letters, digits and single inner
     *             hyphens, starting with a letter, unique in the owner
     * @return the specification of the clip, to declare its alternative text, its transcript and its variants
     * @throws NullPointerException if {@code name} is {@code null}
     * @see ReleaseEntrySpec#clip(String)
     */
    @NotNull
    @CheckReturnValue
    ClipSpec clip(@NotNull final String name);

    /**
     * Declares frames: two to six of the owner's screenshots, each with a caption, that walk through a gesture step by
     * step.
     *
     * <p>Frames show the steps of something that a single picture cannot, at the reader's own pace: nothing moves on
     * its own, the reader moves from one frame to the next. Each frame names a screenshot declared with
     * {@link #screenshot(String)}, whose alternative text and variants it keeps, and a caption of at most
     * {@value FramesDefinition#MAX_CAPTION_LENGTH} characters. {@link ReleaseEntrySpec} shows an example.
     *
     * @param name the name of the frames, for example {@code place-object}; lower-case letters, digits and single
     *             inner hyphens, starting with a letter, unique in the owner
     * @return the specification of the frames, to declare each frame
     * @throws NullPointerException if {@code name} is {@code null}
     * @see ReleaseEntrySpec#frames(String)
     */
    @NotNull
    @CheckReturnValue
    FramesSpec frames(@NotNull final String name);

    /**
     * Declares an area of the owner's work, such as Painting or Objects, by which the changelog groups changes.
     *
     * <p>Areas are declared once and named by every release's changes with {@link ReleaseEntrySpec#in(String)}, so
     * the same area reads the same in every release. A name has at most {@value ReleaseArea#MAX_NAME_LENGTH}
     * characters:
     * {@snippet lang=java id=declareArea :
     * module.area("painting").name("Painting").name("de", "Malen").name("ja", "描画");
     * }
     *
     * @param id the id of the area, for example {@code painting}; lower-case letters, digits and single inner
     *           hyphens, starting with a letter, unique in the owner
     * @return the specification of the area, to declare its name
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    AreaSpec area(@NotNull final String id);

    /**
     * Declares an illustration and returns its specification.
     *
     * <p>A highlight names an illustration with {@link ReleaseEntrySpec#illustration(String)}; the rules are those of
     * {@link ModuleSpec#illustration(String)}.
     *
     * @param name the name of the illustration, for example {@code place-objects}
     * @return the specification of the illustration, to declare the steps of its scene; a still picture ignores it
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    IllustrationSpec illustration(@NotNull final String name);
}
