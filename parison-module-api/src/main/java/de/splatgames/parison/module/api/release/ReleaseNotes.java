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
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonPlace;
import de.splatgames.parison.module.api.internal.ModuleRecorder;
import de.splatgames.parison.module.api.media.Clip;
import de.splatgames.parison.module.api.media.ClipDefinition;
import de.splatgames.parison.module.api.media.FramesDefinition;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.media.ScreenshotDefinition;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The checked release notes of one owner, a module or Parison itself: its releases, the areas they are grouped by,
 * the screenshots, clips, frames and illustrations they show, and why any part of the declaration was left out.
 *
 * <p>A module's notes are part of its {@link ModuleDefinition#releaseNotes() definition}. Parison declares its own with
 * {@link #declare(String, Collection, Consumer)}, through the same {@link ReleaseNotesSpec} and the same checks, so
 * news of Parison and news of a module look and behave alike.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseNotesSpec
 */
public final class ReleaseNotes {

    /**
     * The owner's own version, or {@code null} if it was not valid.
     */
    @Nullable
    private final SemanticVersion version;

    /**
     * The releases, newest first.
     */
    @NotNull
    private final List<ReleaseDefinition> releases;

    /**
     * The screenshots in declaration order.
     */
    @NotNull
    private final List<ScreenshotDefinition> screenshots;

    /**
     * The illustrations in declaration order.
     */
    @NotNull
    private final List<IllustrationDefinition> illustrations;

    /**
     * The clips, frames and areas in declaration order.
     */
    @NotNull
    private final Assets assets;

    /**
     * Why releases or screenshots were left out.
     */
    @NotNull
    private final List<String> warnings;

    /**
     * Which texts lack a translation.
     */
    @NotNull
    private final List<String> untranslated;

    /**
     * The same, as the texts and their missing languages.
     */
    @NotNull
    private final List<Untranslated> missing;

    /**
     * Creates release notes from checked parts.
     *
     * @param version       the owner's version, or {@code null}
     * @param releases      the releases, newest first
     * @param screenshots   the screenshots
     * @param illustrations the illustrations
     * @param assets        the clips, frames and areas
     * @param warnings      why parts were left out
     * @param untranslated  which texts lack a translation
     * @param missing       the same, as the texts and their missing languages
     */
    ReleaseNotes(@Nullable final SemanticVersion version,
                 @NotNull final List<ReleaseDefinition> releases,
                 @NotNull final List<ScreenshotDefinition> screenshots,
                 @NotNull final List<IllustrationDefinition> illustrations,
                 @NotNull final Assets assets,
                 @NotNull final List<String> warnings,
                 @NotNull final List<String> untranslated,
                 @NotNull final List<Untranslated> missing) {
        this.version = version;
        this.releases = List.copyOf(releases);
        this.screenshots = List.copyOf(screenshots);
        this.illustrations = List.copyOf(illustrations);
        this.assets = Objects.requireNonNull(assets, "assets");
        this.warnings = List.copyOf(warnings);
        this.untranslated = List.copyOf(untranslated);
        this.missing = List.copyOf(missing);
    }

    /**
     * Runs and checks a declaration of release notes outside a module, as Parison declares its own.
     *
     * <p>The declaration may declare releases, areas, screenshots, clips, frames and illustrations. It names no
     * activities and no document types, so its entries name the audiences
     * {@link ReleaseEntrySpec#forAdministrators()} and {@link ReleaseEntrySpec#forEveryone()}, or none; its
     * "Show me" targets are {@link ParisonPlace}s, named with {@link ReleaseEntrySpec#opens(ParisonPlace)} exactly as a
     * module names them. The files of its screenshots, clips and illustrations are not read here: the caller checks
     * them with {@link Screenshot#checkFiles(Collection, java.util.function.Function)},
     * {@link Clip#checkFiles(Collection, java.util.function.Function)} and
     * {@link Illustration#check(IllustrationDefinition, byte[])}, as the server does for a module's jar.
     *
     * @param version     the owner's version, for example {@code 0.5.0}; a release above it is left out
     * @param languages   the languages every text is expected in besides the owner's own, for the notes of
     *                    {@link #untranslated()}
     * @param declaration declares the release notes
     * @return the checked release notes
     * @throws NullPointerException if an argument is or contains {@code null}
     * @throws IllegalArgumentException if {@code version} is not a semantic version, or an illustration breaks a rule
     *                                  of {@link ModuleSpec#illustration(String)}; illustrations are not optional news,
     *                                  so a broken one is an error, not a warning
     * @throws IllegalStateException if the declaration keeps the specification and calls it after it returned
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static ReleaseNotes declare(@NotNull final String version,
                                       @NotNull final Collection<String> languages,
                                       @NotNull final Consumer<? super ReleaseNotesSpec> declaration) {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(languages, "languages");
        Objects.requireNonNull(declaration, "declaration");
        return ModuleRecorder.declareNotes(SemanticVersion.parse(version), List.copyOf(languages), declaration);
    }

    /**
     * Returns the owner's own version, above which no release is kept.
     *
     * @return the version, or empty if the owner's declaration had no valid one
     */
    @NotNull
    public Optional<SemanticVersion> version() {
        return Optional.ofNullable(this.version);
    }

    /**
     * Returns the releases that passed the checks.
     *
     * @return the releases, newest first, at most {@value ReleaseDefinition#MAX_RELEASES}
     */
    @NotNull
    @Unmodifiable
    public List<ReleaseDefinition> releases() {
        return this.releases;
    }

    /**
     * Returns one release.
     *
     * @param version the version, for example {@code 1.1.0}
     * @return the release, or empty if none of that version passed the checks
     * @throws NullPointerException if {@code version} is {@code null}
     * @throws IllegalArgumentException if {@code version} is not a semantic version
     */
    @NotNull
    public Optional<ReleaseDefinition> release(@NotNull final String version) {
        final SemanticVersion wanted = SemanticVersion.parse(Objects.requireNonNull(version, "version"));
        return this.releases.stream().filter(release -> release.version().equals(wanted)).findFirst();
    }

    /**
     * Returns the screenshots that passed the checks of their declaration.
     *
     * @return the screenshots in declaration order
     */
    @NotNull
    @Unmodifiable
    public List<ScreenshotDefinition> screenshots() {
        return this.screenshots;
    }

    /**
     * Returns one screenshot.
     *
     * @param name the screenshot name
     * @return the screenshot, or empty if none of that name passed the checks
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public Optional<ScreenshotDefinition> screenshot(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.screenshots.stream().filter(screenshot -> screenshot.name().equals(name)).findFirst();
    }

    /**
     * Returns the clips that passed the checks of their declaration.
     *
     * @return the clips in declaration order
     */
    @NotNull
    @Unmodifiable
    public List<ClipDefinition> clips() {
        return this.assets.clips();
    }

    /**
     * Returns one clip.
     *
     * @param name the clip name
     * @return the clip, or empty if none of that name passed the checks
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public Optional<ClipDefinition> clip(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.assets.clips().stream().filter(clip -> clip.name().equals(name)).findFirst();
    }

    /**
     * Returns the frame sequences that passed the checks of their declaration.
     *
     * @return the frames in declaration order; each names screenshots that passed theirs
     */
    @NotNull
    @Unmodifiable
    public List<FramesDefinition> frames() {
        return this.assets.frames();
    }

    /**
     * Returns one frame sequence.
     *
     * @param name the name of the frames
     * @return the frames, or empty if none of that name passed the checks
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public Optional<FramesDefinition> frames(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.assets.frames().stream().filter(frames -> frames.name().equals(name)).findFirst();
    }

    /**
     * Returns the areas of the owner's work, by which the changelog groups changes.
     *
     * @return the areas in declaration order
     */
    @NotNull
    @Unmodifiable
    public List<ReleaseArea> areas() {
        return this.assets.areas();
    }

    /**
     * Returns the owner's illustrations, which highlights refer to by name.
     *
     * @return the illustrations in declaration order
     */
    @NotNull
    @Unmodifiable
    public List<IllustrationDefinition> illustrations() {
        return this.illustrations;
    }

    /**
     * Returns why releases or screenshots were left out, one sentence each.
     *
     * @return the warnings in declaration order; empty if every part passed
     */
    @NotNull
    @Unmodifiable
    public List<String> warnings() {
        return this.warnings;
    }

    /**
     * Returns which texts lack a translation into a language the owner's name has, one sentence per highlight, entry
     * or screenshot.
     *
     * <p>A missing translation is no reason to leave anything out: people in that language read the owner's own text.
     *
     * @return the notes; empty if every text is translated
     */
    @NotNull
    @Unmodifiable
    public List<String> untranslated() {
        return this.untranslated;
    }

    /**
     * Returns the same as {@link #untranslated()}, as the texts themselves and the languages each lacks, for a page
     * that names them in its reader's language: a highlight's title, an entry's text, or a screenshot's alternative
     * text.
     *
     * @return the texts in the order of {@link #untranslated()}; empty if every text is translated
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    public List<Untranslated> untranslatedTexts() {
        return this.missing;
    }

    /**
     * The clips, frames and areas of release notes, checked together.
     *
     * @param clips  the clips in declaration order
     * @param frames the frame sequences in declaration order
     * @param areas  the areas in declaration order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Assets(@NotNull List<ClipDefinition> clips,
                  @NotNull List<FramesDefinition> frames,
                  @NotNull List<ReleaseArea> areas) {

        /**
         * Copies the components.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Assets {
            clips = List.copyOf(clips);
            frames = List.copyOf(frames);
            areas = List.copyOf(areas);
        }
    }

    /**
     * A text of the release notes without a translation into some of the languages the owner's name has.
     *
     * @param text      the text, a highlight's title, an entry's text or a screenshot's alternative text
     * @param languages the language tags it lacks, in the order of the owner's languages
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Untranslated(@NotNull LocalizedText text, @NotNull List<String> languages) {

        /**
         * Creates the note.
         *
         * @param text      the text
         * @param languages the language tags it lacks
         * @throws NullPointerException if an argument is or contains {@code null}
         */
        public Untranslated {
            Objects.requireNonNull(text, "text");
            languages = List.copyOf(languages);
        }
    }

    /**
     * Describes the notes by their size.
     *
     * @return for example {@code ReleaseNotes[3 releases, 1 warning]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ReleaseNotes[" + this.releases.size() + (this.releases.size() == 1 ? " release, " : " releases, ")
                + this.warnings.size() + (this.warnings.size() == 1 ? " warning]" : " warnings]");
    }
}
