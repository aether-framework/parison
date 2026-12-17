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
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.testing.ModuleTester;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one release: its date, its headline and lead, its highlights, its features and its
 * entries.
 *
 * <p>The changelog tells each release as a story: the {@linkplain #headline(String) headline} and the
 * {@linkplain #lead(String) lead} say in a sentence or two what the release is about, the first highlight follows with
 * its picture at full width, then the features with their pictures beside their text, then the smaller entries by area
 * and the fixes as a compact list. The three tiers are:
 *
 * <p>A <b>highlight</b> is what makes a release worth a page: a feature people use every day, told in a title and a
 * sentence, with a picture. Parison opens its short page of news only for releases with a highlight that concerns the
 * person, and shows at most five cards on it however many releases they missed, so a highlight is rare: most releases
 * have none. A <b>feature</b> is worth a section of the release's story, with a title, a text and a picture, a clip
 * or a sequence of frames, but not a page: it never opens the page of news, so a patch release may have features. An
 * <b>entry</b> is one line in the changelog, typed by {@link ChangeKind}; with a title it takes a place in the grid of
 * smaller changes, without one it is a line of the compact list. All three are declared with
 * {@link ReleaseEntrySpec}, and {@link ReleaseEntrySpec#and()} returns here to declare the next:
 * {@snippet lang=java id=declarePatchRelease :
 * module.release("0.9.1")
 *         .entry(ChangeKind.FIXED, "spawn-on-hidden-layer")
 *             .text("Spawn points no longer land on hidden layers.")
 *             .text("de", "Spawnpunkte landen nicht mehr auf ausgeblendeten Ebenen.")
 *             .text("ja", "スポーン地点が非表示のレイヤーに置かれなくなりました。")
 *             .forActivities("place-objects");
 * }
 *
 * A release told as a story:
 * {@snippet lang=java id=declareReleaseStory :
 * module.release("1.2.0")
 *         .on("2026-12-12")
 *         .headline("Maps you paint and furnish together")
 *         .headline("de", "Karten, die ihr zusammen malt und einrichtet")
 *         .lead("Every tool of Tiled works on the map now, and objects move as a group.")
 *         .lead("de", "Jedes Werkzeug von Tiled arbeitet jetzt auf der Karte, und Objekte bewegen sich als "
 *                 + "Gruppe.")
 *         .highlight("paint-tools")
 *             .title("Paint with every tool")
 *             .title("de", "Mit jedem Werkzeug malen")
 *             .text("Stamp, erase, fill and draw lines and shapes with Tiled's keys.")
 *             .text("de", "Stempeln, radieren, füllen, Linien und Formen zeichnen, mit den Tasten von Tiled.")
 *             .illustration("paint-maps")
 *             .in("painting")
 *         .and()
 *         .feature(ChangeKind.NEW, "animate-tiles")
 *             .title("Animate tiles")
 *             .title("de", "Kacheln animieren")
 *             .text("Give a tile frames, and the map plays it as the game will.")
 *             .text("de", "Gib einer Kachel Bilder, und die Karte spielt sie ab wie das Spiel.")
 *             .clip("animate-tiles")
 *             .in("tilesets")
 *         .and()
 *         .entry(ChangeKind.NEW, "random-mode")
 *             .title("Random mode")
 *             .title("de", "Zufallsmodus")
 *             .text("The stamp picks among the selected tiles by their probability.")
 *             .text("de", "Der Stempel wählt unter den ausgewählten Kacheln nach ihrer Wahrscheinlichkeit.")
 *             .in("painting")
 *         .and()
 *         .entry(ChangeKind.FIXED, "undo-paste")
 *             .text("Undo after pasting objects takes back the paste alone.")
 *             .text("de", "Rückgängig nach dem Einfügen von Objekten nimmt nur das Einfügen zurück.");
 * }
 *
 * <h2>Rules</h2>
 * Like {@link ModuleSpec}, the methods record what they get and only {@code null} arguments are rejected right away;
 * unlike the rest of a declaration, a release that breaks a rule is left out with a warning instead of refusing the
 * module, see {@link ReleaseNotesSpec}.
 * <ul>
 *   <li>The date is declared at most once, as an ISO date such as {@code 2026-11-28}.</li>
 *   <li>Ids of highlights and entries have 1 to {@value DocumentType#MAX_NAME_LENGTH} characters: lower-case letters,
 *       digits and single inner hyphens, starting with a letter, each id once in the release.</li>
 *   <li>A release has at most {@value ReleaseDefinition#MAX_HIGHLIGHTS} highlights, of the kinds
 *       {@link ChangeKind#NEW} and {@link ChangeKind#IMPROVED}, none in a patch release; at most
 *       {@value ReleaseDefinition#MAX_FEATURES} features, of the kinds {@link ChangeKind#NEW},
 *       {@link ChangeKind#IMPROVED} and {@link ChangeKind#CHANGED}; and at most {@value ReleaseDefinition#MAX_ENTRIES}
 *       entries.</li>
 *   <li>The headline and the lead are optional and declared at most once each: a headline of at most
 *       {@value ReleaseDefinition#MAX_HEADLINE_LENGTH} characters, a lead of at most
 *       {@value LocalizedText#MAX_LENGTH}, both without a line break. Without a headline the changelog names the
 *       release by its owner and version; {@link ModuleTester#releases()} warns about a release with highlights but no
 *       headline.</li>
 * </ul>
 *
 * <p>Instances are confined to the thread that runs the declaration; Parison implements the interface, modules do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseNotesSpec#release(String)
 * @see ReleaseDefinition
 */
@ApiStatus.NonExtendable
public interface ReleaseSpec {

    /**
     * Declares the day the release came out, which the changelog shows beside the version.
     *
     * @param isoDate the date, for example {@code 2026-11-28}
     * @return this specification
     * @throws NullPointerException if {@code isoDate} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseSpec on(@NotNull final String isoDate);

    /**
     * Declares the headline of the release: what it is about, in a few words, for example
     * {@code Maps you paint and furnish together}.
     *
     * @param headline the headline in the owner's own language
     * @return this specification
     * @throws NullPointerException if {@code headline} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseSpec headline(@NotNull final String headline);

    /**
     * Declares the headline in one language.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param headline    the headline in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ReleaseSpec headline(@NotNull final String languageTag, @NotNull final String headline);

    /**
     * Declares the lead of the release: one or two sentences under the headline that say what changes for the people
     * who use it.
     *
     * @param lead the lead in the owner's own language
     * @return this specification
     * @throws NullPointerException if {@code lead} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ReleaseSpec lead(@NotNull final String lead);

    /**
     * Declares the lead in one language.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param lead        the lead in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ReleaseSpec lead(@NotNull final String languageTag, @NotNull final String lead);

    /**
     * Declares a highlight of the kind {@link ChangeKind#NEW}: something people can do now.
     *
     * @param id the id of the highlight, unique in the release
     * @return the specification of the highlight; it needs a title and a text
     * @throws NullPointerException if {@code id} is {@code null}
     * @see #highlight(ChangeKind, String)
     */
    @NotNull
    @CheckReturnValue
    ReleaseEntrySpec highlight(@NotNull final String id);

    /**
     * Declares a highlight of a kind: {@link ChangeKind#NEW} or {@link ChangeKind#IMPROVED}.
     *
     * <p>A highlight has a {@linkplain ReleaseEntrySpec#title(String) title} and a text, and may have an
     * {@linkplain ReleaseEntrySpec#illustration(String) illustration} and a
     * {@linkplain ReleaseEntrySpec#screenshot(String) screenshot}. The other kinds are never highlights: a fix or a
     * change is news for the changelog, not for a page.
     *
     * @param kind the kind, {@code NEW} or {@code IMPROVED}
     * @param id   the id of the highlight, unique in the release
     * @return the specification of the highlight
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    ReleaseEntrySpec highlight(@NotNull final ChangeKind kind, @NotNull final String id);

    /**
     * Declares a feature: a section of the release's story with a title, a text and a picture, a clip or frames.
     *
     * <p>A feature is shown in the changelog like a highlight, its picture beside its text, but it never opens the
     * page of news, so a patch release may have features too. It is of the kind {@link ChangeKind#NEW},
     * {@link ChangeKind#IMPROVED} or {@link ChangeKind#CHANGED}, and needs a
     * {@linkplain ReleaseEntrySpec#title(String) title}.
     *
     * @param kind the kind, {@code NEW}, {@code IMPROVED} or {@code CHANGED}
     * @param id   the id of the feature, unique in the release
     * @return the specification of the feature; it needs a title and a text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    ReleaseEntrySpec feature(@NotNull final ChangeKind kind, @NotNull final String id);

    /**
     * Declares an entry: one line of the changelog.
     *
     * @param kind the kind of change
     * @param id   the id of the entry, unique in the release
     * @return the specification of the entry; it needs a text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    ReleaseEntrySpec entry(@NotNull final ChangeKind kind, @NotNull final String id);
}
