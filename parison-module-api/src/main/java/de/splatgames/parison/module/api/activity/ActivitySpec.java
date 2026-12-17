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

package de.splatgames.parison.module.api.activity;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.media.IllustrationSpec;
import de.splatgames.parison.module.api.work.WorkQueue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one activity: a thing a person does in a project with the module, named in their words.
 *
 * <p>Parison asks a person which activities they do, the same way for every module, before any of the module's code
 * runs in the browser, and sets the app up from the answer: the document types of the chosen activities open first,
 * the {@linkplain WorkQueue work queues} that serve them are listed first, and Parison asks for the person's language
 * when an activity is done in one language. An activity therefore describes work, not the interface:
 * {@snippet lang=java id=declareActivities :
 * module.activity("paint-maps")
 *         .displayName("Paint maps")
 *         .displayName("de", "Karten malen")
 *         .displayName("ja", "マップを描く")
 *         .description("Lay out terrain and decoration on the tile layers")
 *         .areas(MAP, TILESET);
 * module.activity("place-objects")
 *         .displayName("Place objects")
 *         .displayName("de", "Objekte platzieren")
 *         .description("Put spawn points, items and triggers on the maps")
 *         .areas(MAP);
 * module.activity("letter-signs")
 *         .displayName("Letter signs")
 *         .description("Write the texts on signs and boards, one language at a time")
 *         .areas(MAP)
 *         .perLanguage();
 * }
 *
 * <h2>Rules</h2>
 * Like {@link ModuleSpec}, the methods record what they get and {@link ModuleDefinition#of(ParisonModule)} reports
 * every problem together; only {@code null} arguments are rejected right away.
 * <ul>
 *   <li>The id given to {@link ModuleSpec#activity(String)} has 1 to {@value DocumentType#MAX_NAME_LENGTH} characters:
 *       lower-case letters {@code a-z}, digits and single inner hyphens, starting with a letter. It is unique in the
 *       module and stays the same across releases, because people's answers are stored by it.</li>
 *   <li>{@link #displayName(String)} is required, exactly once; not blank, at most
 *       {@value ModuleDefinition#MAX_DISPLAY_NAME_LENGTH} characters, no line breaks. Translations follow the rules of
 *       {@link ModuleSpec#displayName(String, String)}.</li>
 *   <li>{@link #description(String)} is optional, at most once, with the rules of a module's description.</li>
 *   <li>{@link #areas(DocumentType...)} names document types the module declares, each once. Without areas the
 *       activity concerns every document type of the module.</li>
 *   <li>{@link #perLanguage()} and {@link #inSourceLanguage()} exclude each other: an activity done in the source
 *       language is already done in one language, the source.</li>
 *   <li>{@link #illustration(String)} names an illustration the module declares with
 *       {@link ModuleSpec#illustration(String)}, at most once.</li>
 *   <li>{@link #demo(String)} names a live demo by the rules of a contribution id, at most once.</li>
 * </ul>
 *
 * <p>Instances are confined to the thread that runs {@code define}; Parison implements the interface, modules do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleSpec#activity(String)
 * @see ActivityDefinition
 */
@ApiStatus.NonExtendable
public interface ActivitySpec {

    /**
     * Declares the name people choose the activity by, for example {@code Paint maps}.
     *
     * <p>Write it as the person would say what they do: a verb and what it acts on, not a feature of the module.
     *
     * @param name the name in the module's own language
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ActivitySpec displayName(@NotNull final String name);

    /**
     * Declares the name of the activity in one language.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param name        the name in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ActivitySpec displayName(@NotNull final String languageTag, @NotNull final String name);

    /**
     * Declares one line that tells a person whether the activity is theirs, for example
     * {@code Put spawn points, items and triggers on the maps}.
     *
     * @param description the description in the module's own language
     * @return this specification
     * @throws NullPointerException if {@code description} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ActivitySpec description(@NotNull final String description);

    /**
     * Declares the description of the activity in one language.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param description the description in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ActivitySpec description(@NotNull final String languageTag, @NotNull final String description);

    /**
     * Declares the document types a person who does the activity works in, which Parison opens first for them.
     *
     * <p>May be called more than once; the types add up in the order given. Without a call, the activity's areas are
     * all document types of the module.
     *
     * @param types document types of this module
     * @return this specification
     * @throws NullPointerException if {@code types} or one of its elements is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ActivitySpec areas(@NotNull final DocumentType<?>... types);

    /**
     * Declares that a person does the activity in one language at a time, such as recording voice lines.
     *
     * <p>When a person chooses such an activity and a module reports work or progress per language, Parison asks for
     * their language and shows them the work in it. Calling the method more than once has no further effect.
     *
     * @return this specification
     */
    @NotNull
    @Contract("-> this")
    ActivitySpec perLanguage();

    /**
     * Declares that a person does the activity in the project's source language, such as writing the dialogue or the
     * source texts that others translate.
     *
     * <p>Parison does not ask a person who chooses only such activities for a language: it takes the source language
     * of the project as their language, the way it asks a translator for theirs. A project without a source language
     * leaves the person without one, as before. Calling the method more than once has no further effect:
     * {@snippet lang=java id=declareSourceActivity :
     * module.activity("write-dialogue")
     *         .displayName("Write dialogue")
     *         .displayName("de", "Dialoge schreiben")
     *         .description("Write what the characters say, in the game's source language")
     *         .areas(CONVERSATION)
     *         .inSourceLanguage();
     * }
     *
     * @return this specification
     */
    @NotNull
    @Contract("-> this")
    ActivitySpec inSourceLanguage();

    /**
     * Declares the picture people see on the activity's card when they choose what they do.
     *
     * <p>Give an activity a picture where its name alone can be read in more than one way, as with two activities that
     * sound alike to a newcomer; the name and the description stay the card's content, and the picture is never read
     * out. The picture can be a still {@linkplain IllustrationSpec illustration} or a scene that shows the work in a
     * few steps:
     * {@snippet lang=java id=illustrateActivity :
     * module.illustration("paint-maps")
     *         .pointTo("brush")
     *         .click()
     *         .layerIn("painted-tiles")
     *         .hold(1200);
     * module.activity("paint-maps")
     *         .displayName("Paint maps")
     *         .areas(MAP, TILESET)
     *         .illustration("paint-maps");
     * }
     *
     * @param name the name of an illustration the module declares with {@link ModuleSpec#illustration(String)}
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ActivitySpec illustration(@NotNull final String name);

    /**
     * Declares the live demo people see on the activity's card: the module's real view, played by Parison against demo
     * data, in place of the illustration.
     *
     * <p>The demo itself is browser code: the module contributes it to the shell's slot {@code shell/demo@1} under this
     * name, with the component, its demo data and a short script. Only the name's form is checked here, since the
     * browser code is not reachable from Java; a name the module's UI does not contribute shows the illustration, which
     * stays the picture wherever the demo cannot run: while the module's UI has not loaded, and when the demo fails.
     * {@snippet lang=java id=demoActivity :
     * module.activity("paint-maps")
     *         .displayName("Paint maps")
     *         .areas(MAP, TILESET)
     *         .illustration("paint-maps")
     *         .demo("paint-a-tile");
     * }
     *
     * @param name the demo's id in {@code shell/demo@1}: a lower-case letter, then up to 47 lower-case letters, digits
     *             or hyphens
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ActivitySpec demo(@NotNull final String name);
}
