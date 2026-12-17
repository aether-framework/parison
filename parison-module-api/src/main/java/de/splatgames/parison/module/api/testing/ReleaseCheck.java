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

package de.splatgames.parison.module.api.testing;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.media.Clip;
import de.splatgames.parison.module.api.media.ClipDefinition;
import de.splatgames.parison.module.api.media.FramesDefinition;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.media.ScreenshotDefinition;
import de.splatgames.parison.module.api.release.ReleaseArea;
import de.splatgames.parison.module.api.release.ReleaseAudience;
import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import de.splatgames.parison.module.api.release.ReleaseNotes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The releases of a module as {@link ModuleTester#releases()} checked them: every release passed the rules and every
 * screenshot file its check, so the module's own test can assert what people will read.
 *
 * <p>Two questions a test asks are built in: whether every text is translated, as strictly as the module wants
 * ({@link #assertTranslated(String...)}), and what a person who does some of the module's activities would see
 * ({@link #concerning(String...)}):
 * {@snippet lang=java id=testReleases :
 * final ReleaseCheck releases = ModuleTester.of(TilemapModule.class).releases()
 *         .assertTranslated("de", "ja");
 * final List<ReleaseEntry> forPainters = releases.concerning("paint-maps");
 * }
 *
 * <h2>Failures</h2>
 * Every assertion throws an {@link AssertionError} with a message that names each text or release at fault, so the
 * class works with any test framework.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleTester#releases()
 */
public final class ReleaseCheck {

    /**
     * The module class, for messages.
     */
    @NotNull
    private final String module;

    /**
     * The checked definition.
     */
    @NotNull
    private final ModuleDefinition definition;

    /**
     * The checked screenshot files by name.
     */
    @NotNull
    private final Map<String, List<Screenshot>> screenshots;

    /**
     * The checked clip files by name.
     */
    @NotNull
    private final Map<String, List<Clip>> clips;

    /**
     * Creates the check.
     *
     * @param module      the module class name
     * @param definition  the checked definition
     * @param screenshots the checked screenshot files by name
     * @param clips       the checked clip files by name
     */
    ReleaseCheck(@NotNull final String module,
                 @NotNull final ModuleDefinition definition,
                 @NotNull final Map<String, List<Screenshot>> screenshots,
                 @NotNull final Map<String, List<Clip>> clips) {
        this.module = module;
        this.definition = definition;
        this.screenshots = Collections.unmodifiableMap(new LinkedHashMap<>(screenshots));
        this.clips = Collections.unmodifiableMap(new LinkedHashMap<>(clips));
    }

    /**
     * Returns the releases.
     *
     * @return the releases, newest first
     */
    @NotNull
    @Unmodifiable
    public List<ReleaseDefinition> releases() {
        return this.definition.releases();
    }

    /**
     * Returns one release.
     *
     * @param version the version, for example {@code 1.1.0}
     * @return the release
     * @throws NullPointerException if {@code version} is {@code null}
     * @throws AssertionError if the module declares no release of that version
     */
    @NotNull
    public ReleaseDefinition release(@NotNull final String version) {
        Objects.requireNonNull(version, "version");
        return this.definition.releaseNotes().release(version).orElseThrow(() -> new AssertionError("The module "
                + this.module + " declares no release " + version + "; it declares " + this.releases().stream()
                .map(release -> release.version().toString()).toList()));
    }

    /**
     * Returns the checked files of the screenshots.
     *
     * @return the variants of each screenshot by name, in declaration order
     */
    @NotNull
    @Unmodifiable
    public Map<String, List<Screenshot>> screenshots() {
        return this.screenshots;
    }

    /**
     * Returns the checked files of the clips.
     *
     * @return the variants of each clip by name, in declaration order
     */
    @NotNull
    @Unmodifiable
    public Map<String, List<Clip>> clips() {
        return this.clips;
    }

    /**
     * Returns what the module may want to improve in its releases without anything being left out: each release
     * with highlights but no headline, which the changelog names by the module and version alone.
     *
     * @return one sentence per finding; empty if there is none
     */
    @NotNull
    @Unmodifiable
    public List<String> warnings() {
        return this.releases().stream().filter(release -> !release.highlights().isEmpty()
                && release.headline().isEmpty()).map(release -> "The release " + release.version() + " has "
                + "highlights but no headline; declare one with headline(...) so the changelog says what it is about")
                .toList();
    }

    /**
     * Returns which texts lack a translation into a language of the module's display name; the server lists the same
     * notes as warnings and shows the module's own text.
     *
     * @return one sentence per highlight, entry or screenshot; empty if every text is translated
     */
    @NotNull
    @Unmodifiable
    public List<String> untranslated() {
        return this.definition.releaseNotes().untranslated();
    }

    /**
     * Asserts that every text of the releases is translated into each language: headlines, leads, titles, texts,
     * the alternative texts and transcripts of screenshots and clips, the captions of frames and the names of areas.
     *
     * @param languageTags the BCP 47 tags every text must have, for example {@code de} and {@code ja}
     * @return this check, to chain further questions
     * @throws NullPointerException if {@code languageTags} or one of its elements is {@code null}
     * @throws AssertionError if a text lacks one of the languages; the message lists each text and what it lacks
     */
    @NotNull
    @Contract("_ -> this")
    public ReleaseCheck assertTranslated(@NotNull final String... languageTags) {
        final List<String> wanted = List.of(Objects.requireNonNull(languageTags, "languageTags"));
        final List<String> problems = new ArrayList<>();
        for (final ReleaseDefinition release : this.releases()) {
            release.headline().ifPresent(headline -> lacks("release " + release.version() + ", headline", headline,
                    wanted, problems));
            release.lead().ifPresent(lead -> lacks("release " + release.version() + ", lead", lead, wanted,
                    problems));
            for (final ReleaseEntry entry : release.all()) {
                final String where = "release " + release.version() + ", " + switch (entry.tier()) {
                    case HIGHLIGHT -> "highlight ";
                    case FEATURE -> "feature ";
                    case ENTRY -> "entry ";
                } + entry.id();
                entry.title().ifPresent(title -> lacks(where + ", title", title, wanted, problems));
                lacks(where + ", text", entry.text(), wanted, problems);
            }
        }
        for (final ScreenshotDefinition screenshot : this.definition.screenshots()) {
            lacks("screenshot " + screenshot.name() + ", alternative text", screenshot.alt(), wanted, problems);
        }
        final ReleaseNotes notes = this.definition.releaseNotes();
        for (final ClipDefinition clip : notes.clips()) {
            lacks("clip " + clip.name() + ", alternative text", clip.alt(), wanted, problems);
            lacks("clip " + clip.name() + ", transcript", clip.transcript(), wanted, problems);
        }
        for (final FramesDefinition frames : notes.frames()) {
            for (final FramesDefinition.Frame frame : frames.frames()) {
                lacks("frames " + frames.name() + ", caption of " + frame.screenshot(), frame.caption(), wanted,
                        problems);
            }
        }
        for (final ReleaseArea area : notes.areas()) {
            lacks("area " + area.id() + ", name", area.name(), wanted, problems);
        }
        if (!problems.isEmpty()) {
            throw new AssertionError("The release notes of " + this.module + " are not translated completely:\n- "
                    + String.join("\n- ", problems));
        }
        return this;
    }

    /**
     * Returns what the releases tell a person who does some of the module's activities, as Parison filters them.
     *
     * <p>The person is a member who edits, chose exactly these activities, and works with the areas of these
     * activities; documents of other types in the project are not counted. The answer holds the highlights and
     * entries of every release that concern them, by {@link ReleaseAudience#concerns(ReleaseAudience.Reader)}.
     *
     * @param activityIds the ids of the activities the person chose, each one the module declares
     * @return the highlights and entries that concern the person, newest release first, highlights before entries
     * @throws NullPointerException if {@code activityIds} or one of its elements is {@code null}
     * @throws AssertionError if an id is not an activity of the module
     */
    @NotNull
    @Unmodifiable
    public List<ReleaseEntry> concerning(@NotNull final String... activityIds) {
        final Set<String> activities = new LinkedHashSet<>(List.of(Objects.requireNonNull(activityIds,
                "activityIds")));
        final Set<String> types = new LinkedHashSet<>();
        for (final String id : activities) {
            final ActivityDefinition activity = this.definition.activity(id).orElseThrow(() -> new AssertionError(
                    "The module " + this.module + " declares no activity " + id));
            activity.areas().stream().map(DocumentType::name).forEach(types::add);
        }
        final ReleaseAudience.Reader reader = new ReleaseAudience.Reader(activities, types, false,
                !this.definition.activities().isEmpty());
        final List<ReleaseEntry> concerning = new ArrayList<>();
        for (final ReleaseDefinition release : this.releases()) {
            release.all().stream().filter(entry -> entry.audience().concerns(reader)).forEach(concerning::add);
        }
        return List.copyOf(concerning);
    }

    /**
     * Describes the check by its module and the number of releases.
     *
     * @return for example {@code ReleaseCheck[com.example.TilemapModule, 2 releases]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ReleaseCheck[" + this.module + ", " + this.releases().size() + " releases]";
    }

    /**
     * Records the languages a text lacks.
     *
     * @param where    which text it is
     * @param text     the text
     * @param wanted   the tags it must have
     * @param problems receives one line if any tag is missing
     */
    private static void lacks(@NotNull final String where,
                              @NotNull final LocalizedText text,
                              @NotNull final List<String> wanted,
                              @NotNull final List<String> problems) {
        final Set<String> present = new LinkedHashSet<>();
        text.translations().keySet().forEach(tag -> present.add(tag.toLowerCase(Locale.ROOT)));
        final List<String> missing = wanted.stream().filter(tag -> !present.contains(tag.toLowerCase(Locale.ROOT)))
                .toList();
        if (!missing.isEmpty()) {
            problems.add(where + " has no " + String.join(", ", missing));
        }
    }
}
