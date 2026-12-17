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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The checked declaration of one screenshot: its name, its alternative text and the variants its files come in.
 *
 * <p>Like an illustration, a screenshot is an asset of its own that highlights refer to by name. The files are not
 * part of the declaration: {@link Screenshot#check(ScreenshotDefinition, Variant, Screenshot.Format, byte[])} checks
 * each of them.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name      the name of the screenshot, unique among the screenshots of its owner
 * @param alt       what the picture shows, for people who cannot see it
 * @param dark      whether every variant comes in the dark theme as well
 * @param languages the languages the screenshot comes in besides its owner's own, in declaration order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScreenshotSpec
 * @see Screenshot
 */
public record ScreenshotDefinition(@NotNull String name,
                                   @NotNull LocalizedText alt,
                                   boolean dark,
                                   @NotNull @Unmodifiable List<String> languages) {

    /**
     * The jar directory of the screenshot files, with its closing slash.
     */
    public static final String DIRECTORY = "META-INF/parison/screenshots/";

    /**
     * The most screenshots an owner declares.
     */
    public static final int MAX_SCREENSHOTS = 32;

    /**
     * The most languages one screenshot comes in besides its owner's own.
     */
    public static final int MAX_LANGUAGES = 8;

    /**
     * The most bytes the files of all screenshots of one owner have together.
     *
     * <p>Parison keeps the checked files in memory to serve them, so the sum is bounded; older screenshots belong in
     * the module's repository, not in every jar.
     */
    public static final int MAX_TOTAL_BYTES = 16 * 1024 * 1024;

    /**
     * Validates the components and copies the languages.
     *
     * @throws NullPointerException if a component is {@code null} or {@code languages} contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScreenshotDefinition {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(alt, "alt");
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
    public List<Variant> variants() {
        final List<Variant> variants = new ArrayList<>();
        final List<String> tags = new ArrayList<>();
        tags.add(null);
        tags.addAll(this.languages);
        for (final String tag : tags) {
            variants.add(new Variant(tag, false));
            if (this.dark) {
                variants.add(new Variant(tag, true));
            }
        }
        return List.copyOf(variants);
    }

    /**
     * Returns the jar entry of one variant's file.
     *
     * @param variant the variant
     * @param format  the file's format
     * @return for example {@code META-INF/parison/screenshots/paint-bucket.de.dark.webp}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public String entry(@NotNull final Variant variant, @NotNull final Screenshot.Format format) {
        Objects.requireNonNull(variant, "variant");
        Objects.requireNonNull(format, "format");
        return DIRECTORY + this.name + (variant.language() == null ? "" : "." + variant.language())
                + (variant.dark() ? ".dark" : "") + "." + format.extension();
    }

    /**
     * One variant of a screenshot: a language and a theme.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param language the BCP 47 tag of the language, or {@code null} for the owner's own language
     * @param dark     whether the variant shows the dark theme
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Variant(@Nullable String language, boolean dark) {

        /**
         * Describes the variant for messages.
         *
         * @return for example {@code de, dark} or {@code light}
         */
        @NotNull
        @Override
        public String toString() {
            return (this.language == null ? "" : this.language + ", ") + (this.dark ? "dark" : "light");
        }
    }
}
