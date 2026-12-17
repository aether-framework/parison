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

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonPlace;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.media.ClipSpec;
import de.splatgames.parison.module.api.testing.ReleaseCheck;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one highlight, feature or entry of a release: its words, whom it concerns, where it
 * leads, the area it belongs to, and, for a highlight or a feature, its picture.
 *
 * <h2>Words</h2>
 * Plain sentences about what people can do now, in the voice of the rest of Parison: no exclamation marks, no
 * "exciting", no marketing. Texts are plain text, never HTML or Markdown, and Parison shows them as they are.
 * <ul>
 *   <li>{@link #text(String)} is required, exactly once: at most {@value LocalizedText#MAX_LENGTH} characters, no line
 *       break.</li>
 *   <li>{@link #title(String)} is required for a highlight and a feature, and optional for an entry: at most
 *       {@value ReleaseEntry#MAX_TITLE_LENGTH} characters, no line break. An entry with a title is shown in the grid
 *       of smaller changes, its title over its text; an entry without one is a line of the compact list, which suits
 *       fixes.</li>
 *   <li>Translations follow the rules of {@link ModuleSpec#displayName(String, String)}. A text that lacks a language
 *       the module's display name has is shown in the module's own language and listed as a warning; a module that
 *       wants every text translated checks it with
 *       {@link ReleaseCheck#assertTranslated(String...)}.</li>
 * </ul>
 *
 * <h2>Whom it concerns</h2>
 * An entry names its audience with the {@code for...} methods; a person sees it when any of them fits, in a project
 * where the module is turned on:
 * <ul>
 *   <li>{@link #forActivities(String...)}: people who chose one of these activities of the module. Most entries
 *       should name activities, the same words a person chose their work by.</li>
 *   <li>{@link #forDocumentTypes(DocumentType...)}: people who chose an activity whose areas include one of these
 *       types, or who work in a project that holds a document of one of them.</li>
 *   <li>{@link #forAdministrators()}: the server's administrators, on the server's page of modules, never on a
 *       project's page of news.</li>
 *   <li>{@link #forEveryone()}: everyone in the project, viewers included; it stands alone.</li>
 * </ul>
 * An entry that names no audience concerns everyone who chose any of the module's activities, or everyone in the
 * project for a module without activities, but never viewers. An {@link ChangeKind#ACTION_NEEDED} entry names at
 * least one audience, and a highlight concerns someone besides administrators.
 * {@snippet lang=java id=declareActionNeeded :
 * module.release("1.0.0")
 *         .entry(ChangeKind.ACTION_NEEDED, "yaml-choices")
 *             .text("YAML exports write the choices of a line as a list below it. Update the engine's import.")
 *             .text("de", "YAML-Exporte schreiben die Antworten einer Zeile als Liste darunter. Passe den "
 *                     + "Import der Engine an.")
 *             .text("ja", "YAML の書き出しでは、行の選択肢がその下にリストとして書かれます。エンジンの読み込みを更新してください。")
 *             .forAdministrators()
 *             .forActivities("write-dialogue")
 *             .documentation("https://docs.example.com/dialogue/yaml-choices")
 *         .and()
 *         .entry(ChangeKind.CHANGED, "unchecked-lines")
 *             .text("Lines that were called Draft are called Unchecked now.")
 *             .text("de", "Zeilen, die Entwurf hießen, heißen jetzt Ungeprüft.")
 *             .text("ja", "「下書き」だった行は「未確認」と呼ばれるようになりました。")
 *             .forEveryone();
 * }
 *
 * <h2>Where it leads</h2>
 * <ul>
 *   <li>{@link #opens(DocumentType)}, {@link #opensPlace(String)} or {@link #opens(ParisonPlace)}: the "Show me" of
 *       the entry, a place in Parison where the change lives, of the module or one of Parison's own; at most
 *       one.</li>
 *   <li>{@link #documentation(String)}: the module's own documentation of the change, {@code https} addresses that
 *       Parison shows as plain links with their host and opens in a new tab; at most
 *       {@value ReleaseEntry#MAX_LINKS}.</li>
 * </ul>
 *
 * <h2>Areas</h2>
 * {@link #in(String)} puts the change into one of the areas the owner declares with
 * {@link ReleaseNotesSpec#area(String)}, such as Painting or Objects. The changelog groups the smaller changes of a
 * release by area, in up to three columns, and names the areas of the features in its table of contents. Changes
 * without an area are grouped by kind.
 *
 * <h2>Pictures</h2>
 * A highlight or a feature may name one {@linkplain #illustration(String) illustration}, one
 * {@linkplain #screenshot(String) screenshot}, and one moving picture: a {@linkplain #demo(String) live demo}, a
 * {@linkplain #clip(String) clip} or a sequence of {@linkplain #frames(String) frames}, at most one of a clip and
 * frames. Parison shows the first of these that can be shown, in this order: the live demo, which is the real view in
 * the person's language and theme; the clip; the frames; the screenshot, in the person's language or else the
 * owner's own, in the person's theme where that variant exists; and the illustration. An entry has no picture: one
 * picture per section of the story, none per line.
 * {@snippet lang=java id=declareFrames :
 * module.screenshot("place-object-1").alt("The Layers panel with the object layer chosen");
 * module.screenshot("place-object-2").alt("A rectangle drawn on the object layer of the inn");
 * module.frames("place-object")
 *         .frame("place-object-1").caption("Choose the object layer").caption("de", "Wähle die Objektebene").and()
 *         .frame("place-object-2").caption("Drag out a rectangle").caption("de", "Ziehe ein Rechteck auf").and();
 * module.release("1.2.0")
 *         .feature(ChangeKind.NEW, "place-objects")
 *             .title("Objects, placed together")
 *             .text("Place doors, spots and areas with the object tools, and move several as one.")
 *             .frames("place-object")
 *             .wide();
 * }
 *
 * <p>The changelog lays a release out by itself: the first highlight at the full width of the page, the other
 * highlights and the features with their picture beside their text on alternating sides. {@link #wide()} is the one
 * hint a module gives: a picture that needs the width, such as a wide map, spans the page like the first highlight.
 *
 * <p>Instances are confined to the thread that runs the declaration; Parison implements the interface, modules do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseSpec
 * @see ReleaseEntry
 */
@ApiStatus.NonExtendable
public interface ReleaseEntrySpec {

    /**
     * Declares the title, for example {@code Fill an area with one click}: required for a highlight and a feature,
     * optional for an entry.
     *
     * @param title the title in the module's own language
     * @return this specification
     * @throws NullPointerException if {@code title} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec title(@NotNull final String title);

    /**
     * Declares the title in one language.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param title       the title in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ReleaseEntrySpec title(@NotNull final String languageTag, @NotNull final String title);

    /**
     * Declares the sentence that says what changed for the person.
     *
     * @param text the text in the module's own language
     * @return this specification
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec text(@NotNull final String text);

    /**
     * Declares the text in one language.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param text        the text in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ReleaseEntrySpec text(@NotNull final String languageTag, @NotNull final String text);

    /**
     * Declares the illustration a highlight or a feature shows, still or as a scene.
     *
     * @param name the name of an illustration declared with {@link ReleaseNotesSpec#illustration(String)}
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec illustration(@NotNull final String name);

    /**
     * Declares the live demo a highlight or a feature plays: the real view of the place that changed, rendered by
     * Parison against demo data, with a short script that shows the new feature at work.
     *
     * <p>The demo itself is browser code, contributed to the shell's slot {@code shell/demo@1} under this name by the
     * module (Parison names its own); only the name's form is checked here. The highlight or feature keeps its
     * illustration, which is required with a demo: it is what people see where the demo cannot run, such as in the
     * changelog read outside a project, while the module is not enabled in the project, or when the demo fails. Only
     * a highlight or a feature plays a demo.
     * {@snippet lang=java id=demoHighlight :
     * module.release("1.1.0")
     *         .highlight("fill-area")
     *             .title("Fill an area with one tile")
     *             .text("Choose the bucket and click a tile; every connected tile like it takes the new one.")
     *             .illustration("paint-maps")
     *             .demo("fill-area")
     *             .forActivities("paint-maps");
     * }
     *
     * @param name the demo's id in {@code shell/demo@1}: a lower-case letter, then up to 47 lower-case letters, digits
     *             or hyphens
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec demo(@NotNull final String name);

    /**
     * Declares the screenshot a highlight or a feature shows where one of its variants fits.
     *
     * @param name the name of a screenshot declared with {@link ReleaseNotesSpec#screenshot(String)}
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec screenshot(@NotNull final String name);

    /**
     * Declares the clip a highlight or a feature plays: a short silent video of the real interface.
     *
     * <p>Parison plays the clip muted and in a loop while it is in view, one moving picture at a time, with a pause
     * control; with reduced motion asked for or a slow connection, it shows the clip's poster and plays only when the
     * person asks. Its transcript is read out to people who cannot see it. {@link ClipSpec} describes the files.
     *
     * @param name the name of a clip declared with {@link ReleaseNotesSpec#clip(String)}
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec clip(@NotNull final String name);

    /**
     * Declares the frames a highlight or a feature shows: a few numbered screenshots with captions that walk through
     * a gesture step by step, which the person moves through at their own pace.
     *
     * @param name the name of frames declared with {@link ReleaseNotesSpec#frames(String)}
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec frames(@NotNull final String name);

    /**
     * Declares that the picture of a highlight or a feature spans the width of the page, like the release's first
     * highlight, instead of standing beside the text.
     *
     * <p>Calling the method more than once has no further effect.
     *
     * @return this specification
     */
    @NotNull
    @Contract("-> this")
    ReleaseEntrySpec wide();

    /**
     * Declares the area the change belongs to.
     *
     * @param area the id of an area declared with {@link ReleaseNotesSpec#area(String)}
     * @return this specification
     * @throws NullPointerException if {@code area} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec in(@NotNull final String area);

    /**
     * Declares that the entry concerns the people who chose one of these activities.
     *
     * <p>May be called more than once; the activities add up, each once.
     *
     * @param activityIds ids of activities the module declares with {@link ModuleSpec#activity(String)}
     * @return this specification
     * @throws NullPointerException if {@code activityIds} or one of its elements is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec forActivities(@NotNull final String... activityIds);

    /**
     * Declares that the entry concerns the people who work with documents of these types.
     *
     * <p>May be called more than once; the types add up, each once.
     *
     * @param types document types the module declares
     * @return this specification
     * @throws NullPointerException if {@code types} or one of its elements is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec forDocumentTypes(@NotNull final DocumentType<?>... types);

    /**
     * Declares that the entry concerns the server's administrators, who see it on the server's page of modules.
     *
     * <p>Calling the method more than once has no further effect.
     *
     * @return this specification
     */
    @NotNull
    @Contract("-> this")
    ReleaseEntrySpec forAdministrators();

    /**
     * Declares that the entry concerns everyone in a project where the module is turned on, viewers included.
     *
     * <p>Use it for a change in what everybody reads, such as a renamed state; it names no other audience. Calling the
     * method more than once has no further effect.
     *
     * @return this specification
     */
    @NotNull
    @Contract("-> this")
    ReleaseEntrySpec forEveryone();

    /**
     * Declares that "Show me" opens the area of a document type of the module.
     *
     * @param type a document type the module declares
     * @return this specification
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec opens(@NotNull final DocumentType<?> type);

    /**
     * Declares that "Show me" opens a place of the module, a page its browser code declares by name.
     *
     * <p>The name has the form of an activity id. Places are declared in the browser, so the server checks only the
     * form; where the module's interface declares no place of that name, Parison offers no "Show me". One of
     * Parison's own places is named with {@link #opens(ParisonPlace)} instead; Parison's own notes, which have no
     * places of a module, use only that.
     *
     * @param place the name of the place, for example {@code tile-palette}
     * @return this specification
     * @throws NullPointerException if {@code place} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec opensPlace(@NotNull final String place);

    /**
     * Declares that "Show me" opens one of Parison's own places, such as the project's languages or the server's
     * page of modules.
     *
     * <p>Modules and Parison's own notes name these places alike. A place of the
     * {@linkplain ParisonPlace.Scope#SERVER server} is for administrators: the entry must name
     * {@link #forAdministrators()} in its audience, or the release is left out with a warning. Parison offers the
     * place only to a person who can open it, a project's place only within a project and a server's place only to
     * an administrator; anyone else sees the entry without "Show me". {@link ParisonPlace} shows an example.
     *
     * @param place the place
     * @return this specification
     * @throws NullPointerException if {@code place} is {@code null}
     * @see ParisonPlace
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec opens(@NotNull final ParisonPlace place);

    /**
     * Declares the address of the module's documentation of the change.
     *
     * <p>An entry has at most {@value ReleaseEntry#MAX_LINKS} addresses, each declared with a call of its own; they
     * are shown as plain links, never previewed. Only the form of an address is checked, never whether it can be
     * reached, since a server is often offline.
     *
     * <p>The address is an absolute {@code https} URL with a host, without user name or password, of at most
     * {@value ReleaseEntry#MAX_DOCUMENTATION_LENGTH} characters, all of them printable ASCII: a host with letters from
     * other scripts is written in its {@code xn--} form, so the host people see is the host they reach.
     *
     * @param url the address, for example {@code https://docs.example.com/tilemap/bucket}
     * @return this specification
     * @throws NullPointerException if {@code url} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseEntrySpec documentation(@NotNull final String url);

    /**
     * Returns to the release, to declare its next highlight, feature or entry.
     *
     * @return the specification of the release
     */
    @NotNull
    ReleaseSpec and();
}
