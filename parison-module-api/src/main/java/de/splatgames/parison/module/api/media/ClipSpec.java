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
import de.splatgames.parison.module.api.release.ReleaseNotesSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one clip: its alternative text, its transcript and the variants its files come in.
 *
 * <h2>Files</h2>
 * The clip's files live in the jar under {@value ClipDefinition#DIRECTORY}, named after the clip, its language and
 * its theme, each with a poster, the still shown before the clip plays and wherever it does not:
 * <ul>
 *   <li>{@code <name>.webm} or {@code <name>.mp4}, and {@code <name>.poster.png} or {@code <name>.poster.webp}: the
 *       light theme in the owner's own language, always required;</li>
 *   <li>{@code <name>.dark.webm} and its poster {@code <name>.dark.poster.webp}: the dark theme, required once
 *       {@link #dark()} is declared;</li>
 *   <li>{@code <name>.<language>.webm} and {@code <name>.<language>.dark.webm}, each with its poster: one per
 *       language named with {@link #languages(String...)}, in the light and, with {@code dark()}, the dark
 *       theme.</li>
 * </ul>
 * {@link Clip} lists the rules for the files: a WebM or an MP4 of one video track and no sound, 16:10, at most
 * {@value Clip#MAX_SECONDS} seconds and {@value Clip#MAX_BYTES} bytes. Parison shows a person the variant in their
 * language, else the one in the owner's own, and within it the variant of their theme, else the light one.
 *
 * <h2>Words</h2>
 * <ul>
 *   <li>{@link #alt(String)} is required, exactly once: what the clip shows, in a sentence, for its name. It is not a
 *       file name, and at most {@value LocalizedText#MAX_LENGTH} characters.</li>
 *   <li>{@link #transcript(String)} is required, exactly once: what happens in the clip, step by step, for people who
 *       cannot see it; at most {@value LocalizedText#MAX_LENGTH} characters. Keep a clip short enough that its
 *       transcript fits.</li>
 * </ul>
 * Text in a clip is never translated, so a clip that shows words comes in the languages its owner speaks; the
 * transcript and the alternative text are translated like any text.
 *
 * <p>Instances are confined to the thread that runs the declaration; Parison implements the interface, modules do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseNotesSpec#clip(String)
 * @see Clip
 */
@ApiStatus.NonExtendable
public interface ClipSpec {

    /**
     * Declares what the clip shows, for people who cannot see it.
     *
     * @param text the alternative text in the owner's own language
     * @return this specification
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ClipSpec alt(@NotNull final String text);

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
    ClipSpec alt(@NotNull final String languageTag, @NotNull final String text);

    /**
     * Declares what happens in the clip, step by step, for people who cannot see it.
     *
     * @param text the transcript in the owner's own language
     * @return this specification
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ClipSpec transcript(@NotNull final String text);

    /**
     * Declares the transcript in one language.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param text        the transcript in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    ClipSpec transcript(@NotNull final String languageTag, @NotNull final String text);

    /**
     * Declares that every variant comes in the dark theme as well.
     *
     * <p>Calling the method more than once has no further effect.
     *
     * @return this specification
     */
    @NotNull
    @Contract("-> this")
    ClipSpec dark();

    /**
     * Declares languages the clip comes in besides the owner's own, for clips that show text.
     *
     * <p>May be called more than once; the languages add up, each once, at most
     * {@value ScreenshotDefinition#MAX_LANGUAGES}.
     *
     * @param languageTags BCP 47 language tags, for example {@code de}
     * @return this specification
     * @throws NullPointerException if {@code languageTags} or one of its elements is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    ClipSpec languages(@NotNull final String... languageTags);
}
