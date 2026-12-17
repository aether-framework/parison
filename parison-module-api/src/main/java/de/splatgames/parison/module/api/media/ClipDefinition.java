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
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The checked declaration of one clip: its name, its alternative text, its transcript and the variants its files come
 * in.
 *
 * <p>Like a screenshot, a clip is an asset of its own that highlights and features refer to by name. The files are not
 * part of the declaration: {@link Clip#checkFiles(java.util.Collection, java.util.function.Function)} checks them.
 * The variants are those of a screenshot, the owner's own language and each declared language, in the light and,
 * when declared, the dark theme.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name       the name of the clip, unique among the clips of its owner
 * @param alt        what the clip shows, for people who cannot see it
 * @param transcript what happens in the clip, step by step
 * @param dark       whether every variant comes in the dark theme as well
 * @param languages  the languages the clip comes in besides its owner's own, in declaration order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClipSpec
 * @see Clip
 */
public record ClipDefinition(@NotNull String name,
                             @NotNull LocalizedText alt,
                             @NotNull LocalizedText transcript,
                             boolean dark,
                             @NotNull @Unmodifiable List<String> languages) {

    /**
     * The jar directory of the clip files and their posters, with its closing slash.
     */
    public static final String DIRECTORY = "META-INF/parison/clips/";

    /**
     * The most clips an owner declares.
     */
    public static final int MAX_CLIPS = 16;

    /**
     * The most bytes the files of all clips of one owner have together, posters included.
     *
     * <p>Parison keeps the checked files in memory to serve them, so the sum is bounded.
     */
    public static final int MAX_TOTAL_BYTES = 48 * 1024 * 1024;

    /**
     * Validates the components and copies the languages.
     *
     * @throws NullPointerException if a component is {@code null} or {@code languages} contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ClipDefinition {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(alt, "alt");
        Objects.requireNonNull(transcript, "transcript");
        languages = List.copyOf(Objects.requireNonNull(languages, "languages"));
    }

    /**
     * Returns every variant the files come in: the owner's own language first, then each declared language, each in
     * the light theme and then, if declared, the dark one.
     *
     * @return the variants; the first is the light theme in the owner's own language
     */
    @NotNull
    @Unmodifiable
    public List<ScreenshotDefinition.Variant> variants() {
        return new ScreenshotDefinition(this.name, this.alt, this.dark, this.languages).variants();
    }

    /**
     * Returns the jar entry of one variant's video file.
     *
     * @param variant the variant
     * @param format  the file's format
     * @return for example {@code META-INF/parison/clips/animate-tiles.de.dark.webm}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public String entry(@NotNull final ScreenshotDefinition.Variant variant, @NotNull final Clip.Format format) {
        Objects.requireNonNull(variant, "variant");
        Objects.requireNonNull(format, "format");
        return this.base(variant) + "." + format.extension();
    }

    /**
     * Returns the jar entry of one variant's poster.
     *
     * @param variant the variant
     * @param format  the poster's format
     * @return for example {@code META-INF/parison/clips/animate-tiles.de.dark.poster.webp}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public String posterEntry(@NotNull final ScreenshotDefinition.Variant variant,
                              @NotNull final Screenshot.Format format) {
        Objects.requireNonNull(variant, "variant");
        Objects.requireNonNull(format, "format");
        return this.base(variant) + ".poster." + format.extension();
    }

    /**
     * Returns the jar entry of a variant without its extension.
     *
     * @param variant the variant
     * @return for example {@code META-INF/parison/clips/animate-tiles.de.dark}
     */
    @NotNull
    private String base(@NotNull final ScreenshotDefinition.Variant variant) {
        return DIRECTORY + this.name + (variant.language() == null ? "" : "." + variant.language())
                + (variant.dark() ? ".dark" : "");
    }
}
