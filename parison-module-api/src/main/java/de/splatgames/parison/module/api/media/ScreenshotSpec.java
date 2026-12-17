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

package de.splatgames.parison.module.api.media;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.release.ReleaseNotesSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one screenshot: its alternative text and which variants its files come in.
 *
 * <h2>The files</h2>
 * Every variant is one file in {@code META-INF/parison/screenshots/}, a PNG or a WebP, named after the screenshot:
 * <ul>
 *   <li>{@code <name>.png} or {@code <name>.webp}: the light theme in the module's own language; always
 *       required.</li>
 *   <li>{@code <name>.dark.png}: the dark theme, required when {@link #dark()} is declared.</li>
 *   <li>{@code <name>.<language>.png}: a language, such as {@code paint-bucket.de.png}, required for each tag of
 *       {@link #languages(String...)}, and {@code <name>.<language>.dark.png} as well when {@code dark()} is
 *       declared.</li>
 * </ul>
 * Each file may be a PNG or a WebP, whatever the others are, but not both. Parison picks the variant of the person's
 * language with the lookup of {@link LocalizedText#in(String)}, falls back to the module's own language, usually
 * English, and within that language takes the variant of the person's theme; it shows the highlight's illustration
 * only when the screenshot is missing altogether. Every screenshot is 16:10 and every variant has the size of the
 * first file, so cards line up and the page does not jump. {@link Screenshot} lists the rules a file follows.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>{@link #alt(String)} is required, exactly once: what the picture shows, in at most
 *       {@value LocalizedText#MAX_LENGTH} characters, for people who cannot see it. Translations follow the rules of
 *       {@link ModuleSpec#displayName(String, String)}. Neither the text nor a translation is a file name such as
 *       {@code bucket.png}, and a highlight that shows the screenshot does not repeat its title as the alternative
 *       text: both say nothing to a person who cannot see the picture.</li>
 *   <li>{@link #languages(String...)} names well-formed BCP 47 tags, each once, at most
 *       {@value ScreenshotDefinition#MAX_LANGUAGES}.</li>
 *   <li>A module declares at most {@value ScreenshotDefinition#MAX_SCREENSHOTS} screenshots.</li>
 * </ul>
 * A screenshot that breaks a rule is left out with a warning, like a broken release, and so is every release that
 * shows it.
 *
 * <p>Instances are confined to the thread that runs the declaration; Parison implements the interface, modules do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseNotesSpec#screenshot(String)
 * @see ScreenshotDefinition
 */
@ApiStatus.NonExtendable
public interface ScreenshotSpec {

    /**
     * Declares what the screenshot shows, for people who cannot see it.
     *
     * <p>Say what the picture shows that matters for the highlight, not that it is a screenshot: {@code The map
     * editor with the bucket tool filling a meadow}.
     *
     * @param text the alternative text in the module's own language
     * @return this specification
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ScreenshotSpec alt(@NotNull final String text);

    /**
     * Declares the alternative text in one language.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param text        the alternative text in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ScreenshotSpec alt(@NotNull final String languageTag, @NotNull final String text);

    /**
     * Declares that every variant comes in the dark theme as well, as {@code <name>.dark.png}.
     *
     * <p>Calling the method more than once has no further effect.
     *
     * @return this specification
     */
    @NotNull
    @Contract("-> this")
    ScreenshotSpec dark();

    /**
     * Declares the languages the screenshot comes in besides the module's own, as {@code <name>.<language>.png}.
     *
     * <p>May be called more than once; the languages add up, each once.
     *
     * @param languageTags BCP 47 language tags, for example {@code de} and {@code ja}
     * @return this specification
     * @throws NullPointerException if {@code languageTags} or one of its elements is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ScreenshotSpec languages(@NotNull final String... languageTags);
}
