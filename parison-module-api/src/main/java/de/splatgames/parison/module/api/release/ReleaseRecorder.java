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
import de.splatgames.parison.module.api.ModuleApi;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ParisonPlace;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.internal.DemoNames;
import de.splatgames.parison.module.api.internal.IdSyntax;
import de.splatgames.parison.module.api.media.ClipDefinition;
import de.splatgames.parison.module.api.media.ClipSpec;
import de.splatgames.parison.module.api.media.FrameSpec;
import de.splatgames.parison.module.api.media.FramesDefinition;
import de.splatgames.parison.module.api.media.FramesSpec;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.module.api.media.ScreenshotDefinition;
import de.splatgames.parison.module.api.media.ScreenshotSpec;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.work.ProgressFacet;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Records the releases, screenshots, clips, frames and areas of a declaration and checks them afterwards, for modules
 * and for Parison itself alike.
 *
 * <p>The check never throws for a broken release: each one that breaks a rule is left out and described in a warning,
 * because news must never keep a module from loading. Instances are confined to the thread that runs the
 * declaration.
 *
 * <p>The class is internal to Parison and not for modules: a module declares its releases through
 * {@link ReleaseNotesSpec}, and code outside a module checks release notes with
 * {@link ReleaseNotes#declare(String, Collection, java.util.function.Consumer)}. It is public only because the module
 * recorder records the releases of a declaration with it and lives in another package, while the release values it
 * builds keep their constructors to this package.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ReleaseRecorder {

    /**
     * One word that ends in a picture or video file extension: what an alternative text must not be.
     */
    private static final Pattern FILE_NAME = Pattern.compile(
            "[^\\s]+\\.(?i:png|webp|jpe?g|gif|svg|avif|bmp|webm|mp4|mov|mkv)");

    /**
     * Rejects calls after the declaration has returned.
     */
    @NotNull
    private final Runnable guard;

    /**
     * Every declared release, in declaration order.
     */
    @NotNull
    private final List<Release> releases = new ArrayList<>();

    /**
     * Every declared screenshot, in declaration order.
     */
    @NotNull
    private final List<Shot> screenshots = new ArrayList<>();

    /**
     * Every declared clip, in declaration order.
     */
    @NotNull
    private final List<Film> clips = new ArrayList<>();

    /**
     * Every declared frame sequence, in declaration order.
     */
    @NotNull
    private final List<Sequence> sequences = new ArrayList<>();

    /**
     * Every declared area, in declaration order.
     */
    @NotNull
    private final List<Area> areas = new ArrayList<>();

    /**
     * Creates an empty recorder.
     *
     * @param guard rejects calls after the declaration has returned, by throwing {@link IllegalStateException}
     */
    public ReleaseRecorder(@NotNull final Runnable guard) {
        this.guard = guard;
    }

    /**
     * Records a release and returns its recorder.
     *
     * @param version the version text
     * @return the recorder of the release
     */
    @NotNull
    public ReleaseSpec release(@NotNull final String version) {
        this.guard.run();
        final Release release = new Release(Objects.requireNonNull(version, "version"));
        this.releases.add(release);
        return release;
    }

    /**
     * Records a screenshot and returns its recorder.
     *
     * @param name the screenshot name
     * @return the recorder of the screenshot
     */
    @NotNull
    public ScreenshotSpec screenshot(@NotNull final String name) {
        this.guard.run();
        final Shot shot = new Shot(Objects.requireNonNull(name, "name"));
        this.screenshots.add(shot);
        return shot;
    }

    /**
     * Records a clip and returns its recorder.
     *
     * @param name the clip name
     * @return the recorder of the clip
     */
    @NotNull
    public ClipSpec clip(@NotNull final String name) {
        this.guard.run();
        final Film film = new Film(Objects.requireNonNull(name, "name"));
        this.clips.add(film);
        return film;
    }

    /**
     * Records a frame sequence and returns its recorder.
     *
     * @param name the name of the frames
     * @return the recorder of the frames
     */
    @NotNull
    public FramesSpec frames(@NotNull final String name) {
        this.guard.run();
        final Sequence sequence = new Sequence(Objects.requireNonNull(name, "name"));
        this.sequences.add(sequence);
        return sequence;
    }

    /**
     * Records an area and returns its recorder.
     *
     * @param id the area id
     * @return the recorder of the area
     */
    @NotNull
    public AreaSpec area(@NotNull final String id) {
        this.guard.run();
        final Area area = new Area(Objects.requireNonNull(id, "id"));
        this.areas.add(area);
        return area;
    }

    /**
     * Checks the recorded releases and screenshots and builds the release notes.
     *
     * @param context       what the rest of the declaration declares
     * @param illustrations the owner's checked illustrations
     * @return the checked release notes, with a warning for each part left out
     */
    @NotNull
    public ReleaseNotes check(@NotNull final Context context,
                              @NotNull final List<IllustrationDefinition> illustrations) {
        final List<String> warnings = new ArrayList<>();
        final List<String> untranslated = new ArrayList<>();
        final List<ReleaseNotes.Untranslated> missing = new ArrayList<>();
        final List<ScreenshotDefinition> shots = this.checkScreenshots(context, warnings, untranslated, missing);
        final Map<String, ScreenshotDefinition> shotNames = new LinkedHashMap<>();
        shots.forEach(shot -> shotNames.put(shot.name(), shot));
        final List<ClipDefinition> films = this.checkClips(context, warnings, untranslated, missing);
        final List<FramesDefinition> frames = this.checkFrames(context, shotNames.keySet(), warnings, untranslated,
                missing);
        final List<ReleaseArea> checkedAreas = this.checkAreas(context, warnings, untranslated, missing);
        final Assets assets = new Assets(shotNames, films.stream().map(ClipDefinition::name)
                .collect(Collectors.toCollection(LinkedHashSet::new)), frames.stream()
                .map(FramesDefinition::name).collect(Collectors.toCollection(LinkedHashSet::new)),
                checkedAreas.stream().map(ReleaseArea::id)
                        .collect(Collectors.toCollection(LinkedHashSet::new)));
        final List<ReleaseDefinition> valid = new ArrayList<>();
        final Set<SemanticVersion> versions = new LinkedHashSet<>();
        for (final Release release : this.releases) {
            final List<String> problems = new ArrayList<>();
            final ReleaseDefinition checked = release.check(context, assets, versions, problems);
            if (checked == null || !problems.isEmpty()) {
                warnings.add("The release " + release.version + " is left out: " + String.join("; ", problems));
                continue;
            }
            versions.add(checked.version());
            valid.add(checked);
            untranslated(context, checked, untranslated, missing);
        }
        valid.sort(Comparator.comparing(ReleaseDefinition::version).reversed());
        if (valid.size() > ReleaseDefinition.MAX_RELEASES) {
            final List<ReleaseDefinition> dropped = valid.subList(ReleaseDefinition.MAX_RELEASES, valid.size());
            warnings.add("Only the newest " + ReleaseDefinition.MAX_RELEASES + " releases are kept; "
                    + String.join(", ", dropped.stream().map(release -> release.version().toString()).toList())
                    + " are left out, so remove them from the declaration");
            dropped.clear();
        }
        return new ReleaseNotes(context.version(), valid, shots, illustrations, new ReleaseNotes.Assets(films,
                frames, checkedAreas), warnings, untranslated, missing);
    }

    /**
     * Checks the recorded clips.
     *
     * @param context      what the rest of the declaration declares
     * @param warnings     receives a warning for each clip left out
     * @param untranslated receives a note for each text that lacks a language
     * @param missing      receives the same as the text and its missing languages
     * @return the valid clips in declaration order
     */
    @NotNull
    private List<ClipDefinition> checkClips(@NotNull final Context context,
                                            @NotNull final List<String> warnings,
                                            @NotNull final List<String> untranslated,
                                            @NotNull final List<ReleaseNotes.Untranslated> missing) {
        final List<ClipDefinition> result = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        for (int index = 0; index < this.clips.size(); index++) {
            final Film film = this.clips.get(index);
            final List<String> problems = new ArrayList<>();
            if (index >= ClipDefinition.MAX_CLIPS) {
                problems.add("at most " + ClipDefinition.MAX_CLIPS + " clips are declared");
            }
            checkName(film.name, seen, problems);
            final LocalizedText alt = film.alt.check("the alternative text", LocalizedText.MAX_LENGTH,
                    ".alt(\"What the clip shows\")", true, problems);
            final LocalizedText transcript = film.transcript.check("the transcript", LocalizedText.MAX_LENGTH,
                    ".transcript(\"What happens in the clip, step by step\")", true, problems);
            final List<String> languages = checkLanguages(film.languages, problems);
            if (alt != null && (fileName(alt.text()) || alt.translations().values().stream()
                    .anyMatch(ReleaseRecorder::fileName))) {
                problems.add("the alternative text is a file name; say in a sentence what the clip shows");
            }
            if (alt != null && transcript != null && sameText(alt.text(), transcript.text())) {
                problems.add("the transcript repeats the alternative text; say what happens in the clip, step by step");
            }
            if (!problems.isEmpty() || alt == null || transcript == null) {
                warnings.add("The clip " + film.name + " is left out: " + String.join("; ", problems));
                continue;
            }
            result.add(new ClipDefinition(film.name, alt, transcript, film.dark, languages));
            note(context, alt, "The alternative text of clip " + film.name, untranslated, missing);
            note(context, transcript, "The transcript of clip " + film.name, untranslated, missing);
        }
        return result;
    }

    /**
     * Checks the recorded frame sequences.
     *
     * @param context      what the rest of the declaration declares
     * @param screenshots  the names of the valid screenshots
     * @param warnings     receives a warning for each sequence left out
     * @param untranslated receives a note for each caption that lacks a language
     * @param missing      receives the same as the text and its missing languages
     * @return the valid sequences in declaration order
     */
    @NotNull
    private List<FramesDefinition> checkFrames(@NotNull final Context context,
                                               @NotNull final Set<String> screenshots,
                                               @NotNull final List<String> warnings,
                                               @NotNull final List<String> untranslated,
                                               @NotNull final List<ReleaseNotes.Untranslated> missing) {
        final List<FramesDefinition> result = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        for (int index = 0; index < this.sequences.size(); index++) {
            final Sequence sequence = this.sequences.get(index);
            final List<String> problems = new ArrayList<>();
            if (index >= FramesDefinition.MAX_SEQUENCES) {
                problems.add("at most " + FramesDefinition.MAX_SEQUENCES + " frame sequences are declared");
            }
            checkName(sequence.name, seen, problems);
            if (sequence.frames.size() < FramesDefinition.MIN_FRAMES
                    || sequence.frames.size() > FramesDefinition.MAX_FRAMES) {
                problems.add("it has " + sequence.frames.size() + " frames; frames are "
                        + FramesDefinition.MIN_FRAMES + " to " + FramesDefinition.MAX_FRAMES + " screenshots");
            }
            final List<FramesDefinition.Frame> frames = new ArrayList<>();
            final Set<String> used = new LinkedHashSet<>();
            for (final Frame frame : sequence.frames) {
                if (!screenshots.contains(frame.screenshot)) {
                    problems.add("a frame names the screenshot \"" + frame.screenshot + "\", which is not declared or "
                            + "is left out; declare it with screenshot(\"" + frame.screenshot + "\")");
                } else if (!used.add(frame.screenshot)) {
                    problems.add("the screenshot " + frame.screenshot + " is a frame more than once");
                }
                final LocalizedText caption = frame.captions.check("the caption of frame " + frame.screenshot,
                        FramesDefinition.MAX_CAPTION_LENGTH, ".caption(\"The step the frame shows\")", true,
                        problems);
                if (caption != null) {
                    frames.add(new FramesDefinition.Frame(frame.screenshot, caption));
                }
            }
            if (!problems.isEmpty()) {
                warnings.add("The frames " + sequence.name + " are left out: " + String.join("; ", problems));
                continue;
            }
            result.add(new FramesDefinition(sequence.name, frames));
            for (final FramesDefinition.Frame frame : frames) {
                note(context, frame.caption(), "The caption of frame " + frame.screenshot() + " of " + sequence.name,
                        untranslated, missing);
            }
        }
        return result;
    }

    /**
     * Checks the recorded areas.
     *
     * @param context      what the rest of the declaration declares
     * @param warnings     receives a warning for each area left out
     * @param untranslated receives a note for each name that lacks a language
     * @param missing      receives the same as the text and its missing languages
     * @return the valid areas in declaration order
     */
    @NotNull
    private List<ReleaseArea> checkAreas(@NotNull final Context context,
                                         @NotNull final List<String> warnings,
                                         @NotNull final List<String> untranslated,
                                         @NotNull final List<ReleaseNotes.Untranslated> missing) {
        final List<ReleaseArea> result = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        for (int index = 0; index < this.areas.size(); index++) {
            final Area area = this.areas.get(index);
            final List<String> problems = new ArrayList<>();
            if (index >= ReleaseArea.MAX_AREAS) {
                problems.add("at most " + ReleaseArea.MAX_AREAS + " areas are declared");
            }
            checkName(area.id, seen, problems);
            final LocalizedText name = area.names.check("the name", ReleaseArea.MAX_NAME_LENGTH,
                    ".name(\"Painting\")", true, problems);
            if (!problems.isEmpty() || name == null) {
                warnings.add("The area " + area.id + " is left out: " + String.join("; ", problems));
                continue;
            }
            result.add(new ReleaseArea(area.id, name));
            note(context, name, "The name of area " + area.id, untranslated, missing);
        }
        return result;
    }

    /**
     * Checks the name of a screenshot, clip, frame sequence or area.
     *
     * @param name     the name
     * @param seen     the names checked so far; receives this one
     * @param problems receives what is wrong
     */
    private static void checkName(@NotNull final String name,
                                  @NotNull final Set<String> seen,
                                  @NotNull final List<String> problems) {
        if (!isValidName(name)) {
            problems.add("the name is invalid; use 1 to " + DocumentType.MAX_NAME_LENGTH + " lower-case letters, "
                    + "digits and single inner hyphens, starting with a letter");
        } else if (!seen.add(name)) {
            problems.add("it is declared more than once");
        }
    }

    /**
     * Checks declared languages of a screenshot or a clip.
     *
     * @param declared the declared tags in declaration order
     * @param problems receives what is wrong
     * @return the valid tags in declaration order
     */
    @NotNull
    private static List<String> checkLanguages(@NotNull final List<String> declared,
                                               @NotNull final List<String> problems) {
        final List<String> languages = new ArrayList<>();
        final Set<String> lowered = new LinkedHashSet<>();
        for (final String tag : declared) {
            if (!ProgressFacet.isLanguageTag(tag)) {
                problems.add("the language \"" + tag + "\" is not a well-formed BCP 47 language tag");
            } else if (!lowered.add(tag.toLowerCase(Locale.ROOT))) {
                problems.add("the language " + tag + " is named more than once");
            } else {
                languages.add(tag);
            }
        }
        if (languages.size() > ScreenshotDefinition.MAX_LANGUAGES) {
            problems.add("it comes in " + languages.size() + " languages; the maximum is "
                    + ScreenshotDefinition.MAX_LANGUAGES);
        }
        return languages;
    }

    /**
     * Notes a text that lacks a language the owner's name has.
     *
     * @param context      what the rest of the declaration declares
     * @param text         the text
     * @param what         what the text is, at the start of the note
     * @param untranslated receives the note
     * @param missing      receives the text and its missing languages
     */
    private static void note(@NotNull final Context context,
                             @NotNull final LocalizedText text,
                             @NotNull final String what,
                             @NotNull final List<String> untranslated,
                             @NotNull final List<ReleaseNotes.Untranslated> missing) {
        final List<String> lacking = missing(text, context.languages());
        if (!lacking.isEmpty()) {
            untranslated.add(what + " has no translation for " + String.join(", ", lacking) + "; people in these "
                    + "languages read the owner's own text");
            missing.add(new ReleaseNotes.Untranslated(text, lacking));
        }
    }

    /**
     * Checks the recorded screenshots.
     *
     * @param context      what the rest of the declaration declares
     * @param warnings     receives a warning for each screenshot left out
     * @param untranslated receives a note for each alternative text that lacks a language
     * @param missing      receives the same as the text and its missing languages
     * @return the valid screenshots in declaration order
     */
    @NotNull
    private List<ScreenshotDefinition> checkScreenshots(@NotNull final Context context,
                                                        @NotNull final List<String> warnings,
                                                        @NotNull final List<String> untranslated,
                                                        @NotNull final List<ReleaseNotes.Untranslated> missing) {
        final List<ScreenshotDefinition> result = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        for (int index = 0; index < this.screenshots.size(); index++) {
            final Shot shot = this.screenshots.get(index);
            final List<String> problems = new ArrayList<>();
            if (index >= ScreenshotDefinition.MAX_SCREENSHOTS) {
                problems.add("at most " + ScreenshotDefinition.MAX_SCREENSHOTS + " screenshots are declared");
            }
            checkName(shot.name, seen, problems);
            final LocalizedText alt = shot.alt.check("the alternative text", LocalizedText.MAX_LENGTH,
                    ".alt(\"What the picture shows\")", true, problems);
            final List<String> languages = checkLanguages(shot.languages, problems);
            if (alt != null && (fileName(alt.text()) || alt.translations().values().stream()
                    .anyMatch(ReleaseRecorder::fileName))) {
                problems.add("the alternative text is a file name; say in a sentence what the picture shows");
            }
            if (!problems.isEmpty() || alt == null) {
                warnings.add("The screenshot " + shot.name + " is left out: " + String.join("; ", problems));
                continue;
            }
            result.add(new ScreenshotDefinition(shot.name, alt, shot.dark, languages));
            note(context, alt, "The alternative text of screenshot " + shot.name, untranslated, missing);
        }
        return result;
    }

    /**
     * Notes the texts of a release that lack a language the owner's name has.
     *
     * @param context      what the rest of the declaration declares
     * @param release      the checked release
     * @param untranslated receives one note per highlight or entry with missing languages
     * @param lacking      receives the same as the title, or else the text, and its missing languages
     */
    private static void untranslated(@NotNull final Context context,
                                     @NotNull final ReleaseDefinition release,
                                     @NotNull final List<String> untranslated,
                                     @NotNull final List<ReleaseNotes.Untranslated> lacking) {
        release.headline().ifPresent(headline -> note(context, headline, "The release " + release.version()
                + ": the headline", untranslated, lacking));
        release.lead().ifPresent(lead -> note(context, lead, "The release " + release.version() + ": the lead",
                untranslated, lacking));
        for (final ReleaseEntry entry : release.all()) {
            final Set<String> missing = new LinkedHashSet<>(missing(entry.text(), context.languages()));
            entry.title().ifPresent(title -> missing.addAll(missing(title, context.languages())));
            if (!missing.isEmpty()) {
                untranslated.add("The release " + release.version() + ": " + describe(entry.tier()) + " "
                        + entry.id() + " has no translation for " + String.join(", ", missing)
                        + "; people in these languages read the owner's own text");
                lacking.add(new ReleaseNotes.Untranslated(entry.title().orElse(entry.text()), List.copyOf(missing)));
            }
        }
    }

    /**
     * Names a tier in messages.
     *
     * @param tier the tier
     * @return {@code highlight}, {@code feature} or {@code entry}
     */
    @NotNull
    private static String describe(@NotNull final ReleaseEntry.Tier tier) {
        return switch (tier) {
            case HIGHLIGHT -> "highlight";
            case FEATURE -> "feature";
            case ENTRY -> "entry";
        };
    }

    /**
     * Lists the expected languages a text has no translation for.
     *
     * @param text      the text
     * @param languages the expected language tags
     * @return the missing tags in the order given
     */
    @NotNull
    private static List<String> missing(@NotNull final LocalizedText text,
                                        @NotNull final Collection<String> languages) {
        final Set<String> present = new LinkedHashSet<>();
        text.translations().keySet().forEach(tag -> present.add(tag.toLowerCase(Locale.ROOT)));
        return languages.stream().filter(tag -> !present.contains(tag.toLowerCase(Locale.ROOT))).toList();
    }

    /**
     * Tells whether a text is a file name rather than words, such as {@code bucket.png}.
     *
     * @param text the text
     * @return {@code true} if it is one word that ends in a picture or video file extension
     */
    static boolean fileName(@NotNull final String text) {
        return FILE_NAME.matcher(text.strip()).matches();
    }

    /**
     * Tells whether two texts say the same, ignoring case, surrounding blanks and a closing period.
     *
     * @param first  the first text
     * @param second the second text
     * @return {@code true} if they are the same words
     */
    static boolean sameText(@NotNull final String first, @NotNull final String second) {
        return normalized(first).equals(normalized(second));
    }

    /**
     * Prepares a text for {@link #sameText(String, String)}.
     *
     * @param text the text
     * @return the text stripped, in lower case, without a closing period
     */
    @NotNull
    private static String normalized(@NotNull final String text) {
        final String stripped = text.strip().toLowerCase(Locale.ROOT);
        return stripped.endsWith(".") ? stripped.substring(0, stripped.length() - 1).strip() : stripped;
    }

    /**
     * Tells whether a text is a valid name of an entry, a screenshot or a place: the form of a document type name.
     *
     * @param name the text
     * @return {@code true} for names such as {@code paint-bucket}
     */
    static boolean isValidName(@NotNull final String name) {
        return name.length() <= DocumentType.MAX_NAME_LENGTH && IdSyntax.isValidSegment(name);
    }

    /**
     * Checks a documentation address.
     *
     * @param url      the address as declared
     * @param problems receives what is wrong with it
     * @return the address, or {@code null} if it breaks a rule
     */
    @Nullable
    static URI documentation(@NotNull final String url, @NotNull final List<String> problems) {
        if (url.length() > ReleaseEntry.MAX_DOCUMENTATION_LENGTH) {
            problems.add("the documentation address is " + url.length() + " characters long, the maximum is "
                    + ReleaseEntry.MAX_DOCUMENTATION_LENGTH);
            return null;
        }
        if (url.chars().anyMatch(character -> character < 0x21 || character > 0x7E)) {
            problems.add("the documentation address contains a space, a control character or a character outside "
                    + "ASCII; write a host in other scripts in its xn-- form and escape the path");
            return null;
        }
        if (!url.startsWith("https://")) {
            problems.add("the documentation address " + url + " does not start with https://; Parison links only "
                    + "to https addresses");
            return null;
        }
        final URI uri;
        try {
            uri = new URI(url);
        } catch (final URISyntaxException exception) {
            problems.add("the documentation address " + url + " is malformed: " + exception.getReason());
            return null;
        }
        if (uri.getRawUserInfo() != null) {
            problems.add("the documentation address " + url + " carries a user name or password; remove it");
            return null;
        }
        if (uri.getHost() == null || uri.getHost().isEmpty()) {
            problems.add("the documentation address " + url + " has no host Parison can read");
            return null;
        }
        return uri;
    }

    /**
     * What the rest of a declaration declares, against which releases and screenshots are checked.
     *
     * @param version    the owner's own version, or {@code null} if it is invalid; releases above it are left out
     * @param module     the module id, or {@code null} for Parison itself
     * @param activities the ids of the owner's activities
     * @param types      the owner's document types by name
     * @param illustrations the names of the owner's valid illustrations
     * @param languages  the languages a text is expected in besides the owner's own
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Context(@Nullable SemanticVersion version,
                          @Nullable ModuleId module,
                          @NotNull Set<String> activities,
                          @NotNull Map<String, DocumentType<?>> types,
                          @NotNull Set<String> illustrations,
                          @NotNull List<String> languages) {
    }

    /**
     * The checked assets releases refer to by name.
     *
     * @param screenshots the valid screenshots by name
     * @param clips       the names of the valid clips
     * @param frames      the names of the valid frame sequences
     * @param areas       the ids of the valid areas
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Assets(@NotNull Map<String, ScreenshotDefinition> screenshots,
                          @NotNull Set<String> clips,
                          @NotNull Set<String> frames,
                          @NotNull Set<String> areas) {
    }

    /**
     * The recorded declarations of one text: the default and its translations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Texts {

        /**
         * The declared default texts; more than one is a problem.
         */
        @NotNull
        private final List<String> defaults = new ArrayList<>();

        /**
         * The declared translations as tag and text, in declaration order.
         */
        @NotNull
        private final List<Map.Entry<String, String>> translations = new ArrayList<>();

        /**
         * Creates an empty record.
         */
        Texts() {
        }

        /**
         * Checks the text and builds it.
         *
         * @param what      what the text is, with its article, for example {@code the title}
         * @param maxLength the maximum number of characters of the text and each translation
         * @param example   how to declare the text, for the message about a missing one
         * @param required  whether a missing text is a problem
         * @param problems  receives the problems
         * @return the text, or {@code null} if it is missing or has a problem
         */
        @Nullable
        LocalizedText check(@NotNull final String what,
                            final int maxLength,
                            @NotNull final String example,
                            final boolean required,
                            @NotNull final List<String> problems) {
            final int before = problems.size();
            if (this.defaults.isEmpty()) {
                if (required) {
                    problems.add(what + " is missing; declare it with " + example);
                } else if (!this.translations.isEmpty()) {
                    problems.add(what + " has translations but no text of its own; declare it with " + example);
                }
                return null;
            }
            if (this.defaults.size() > 1) {
                problems.add(what + " is declared " + this.defaults.size() + " times; declare it once");
                return null;
            }
            final String text = this.defaults.getFirst();
            checkLine(what, text, maxLength, problems);
            final Map<String, String> valid = new TreeMap<>();
            final Set<String> seen = new LinkedHashSet<>();
            for (final Map.Entry<String, String> translation : this.translations) {
                final String tag = translation.getKey();
                if (!ProgressFacet.isLanguageTag(tag)) {
                    problems.add("the tag \"" + tag + "\" of " + what + " is not a well-formed BCP 47 language tag");
                } else if (!seen.add(tag.toLowerCase(Locale.ROOT))) {
                    problems.add(what + " is translated more than once for " + tag);
                } else if (checkLine(what + " for " + tag, translation.getValue(), maxLength, problems)) {
                    valid.put(tag, translation.getValue());
                }
            }
            return problems.size() == before ? new LocalizedText(text, valid) : null;
        }

        /**
         * Checks one line of text.
         *
         * @param what      what the text is, for the message
         * @param text      the text
         * @param maxLength the maximum number of characters
         * @param problems  receives the problem
         * @return {@code true} if the text is valid
         */
        private static boolean checkLine(@NotNull final String what,
                                         @NotNull final String text,
                                         final int maxLength,
                                         @NotNull final List<String> problems) {
            if (text.isBlank()) {
                problems.add(what + " is blank");
            } else if (text.length() > maxLength) {
                problems.add(what + " is " + text.length() + " characters long, the maximum is " + maxLength);
            } else if (text.chars().anyMatch(Character::isISOControl)) {
                problems.add(what + " contains a line break or another control character");
            } else {
                return true;
            }
            return false;
        }
    }

    /**
     * Records one release.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Release implements ReleaseSpec {

        /**
         * The version text as declared.
         */
        @NotNull
        private final String version;

        /**
         * Every declared date text.
         */
        @NotNull
        private final List<String> dates = new ArrayList<>();

        /**
         * The declared headlines.
         */
        @NotNull
        private final Texts headlines = new Texts();

        /**
         * The declared leads.
         */
        @NotNull
        private final Texts leads = new Texts();

        /**
         * Every declared highlight, feature and entry, in declaration order.
         */
        @NotNull
        private final List<Entry> entries = new ArrayList<>();

        /**
         * Creates the recorder of a release.
         *
         * @param version the version text
         */
        Release(@NotNull final String version) {
            this.version = version;
        }

        /**
         * Records the date.
         *
         * @param isoDate the date text
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseSpec on(@NotNull final String isoDate) {
            ReleaseRecorder.this.guard.run();
            this.dates.add(Objects.requireNonNull(isoDate, "isoDate"));
            return this;
        }

        /**
         * Records the headline.
         *
         * @param headline the headline
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseSpec headline(@NotNull final String headline) {
            ReleaseRecorder.this.guard.run();
            this.headlines.defaults.add(Objects.requireNonNull(headline, "headline"));
            return this;
        }

        /**
         * Records a translation of the headline.
         *
         * @param languageTag the tag
         * @param headline    the translated headline
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseSpec headline(@NotNull final String languageTag, @NotNull final String headline) {
            ReleaseRecorder.this.guard.run();
            this.headlines.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                    Objects.requireNonNull(headline, "headline")));
            return this;
        }

        /**
         * Records the lead.
         *
         * @param lead the lead
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseSpec lead(@NotNull final String lead) {
            ReleaseRecorder.this.guard.run();
            this.leads.defaults.add(Objects.requireNonNull(lead, "lead"));
            return this;
        }

        /**
         * Records a translation of the lead.
         *
         * @param languageTag the tag
         * @param lead        the translated lead
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseSpec lead(@NotNull final String languageTag, @NotNull final String lead) {
            ReleaseRecorder.this.guard.run();
            this.leads.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                    Objects.requireNonNull(lead, "lead")));
            return this;
        }

        /**
         * Records a highlight of the kind {@link ChangeKind#NEW}.
         *
         * @param id the id
         * @return the recorder of the highlight
         */
        @NotNull
        @Override
        public ReleaseEntrySpec highlight(@NotNull final String id) {
            return this.highlight(ChangeKind.NEW, id);
        }

        /**
         * Records a highlight.
         *
         * @param kind the kind
         * @param id   the id
         * @return the recorder of the highlight
         */
        @NotNull
        @Override
        public ReleaseEntrySpec highlight(@NotNull final ChangeKind kind, @NotNull final String id) {
            return this.add(kind, id, ReleaseEntry.Tier.HIGHLIGHT);
        }

        /**
         * Records a feature.
         *
         * @param kind the kind
         * @param id   the id
         * @return the recorder of the feature
         */
        @NotNull
        @Override
        public ReleaseEntrySpec feature(@NotNull final ChangeKind kind, @NotNull final String id) {
            return this.add(kind, id, ReleaseEntry.Tier.FEATURE);
        }

        /**
         * Records an entry.
         *
         * @param kind the kind
         * @param id   the id
         * @return the recorder of the entry
         */
        @NotNull
        @Override
        public ReleaseEntrySpec entry(@NotNull final ChangeKind kind, @NotNull final String id) {
            return this.add(kind, id, ReleaseEntry.Tier.ENTRY);
        }

        /**
         * Records a highlight, a feature or an entry.
         *
         * @param kind the kind
         * @param id   the id
         * @param tier how the changelog tells it
         * @return its recorder
         */
        @NotNull
        private ReleaseEntrySpec add(@NotNull final ChangeKind kind,
                                     @NotNull final String id,
                                     @NotNull final ReleaseEntry.Tier tier) {
            ReleaseRecorder.this.guard.run();
            final Entry entry = new Entry(this, Objects.requireNonNull(kind, "kind"), Objects.requireNonNull(id,
                    "id"), tier);
            this.entries.add(entry);
            return entry;
        }

        /**
         * Checks the release.
         *
         * @param context  what the rest of the declaration declares
         * @param assets   the checked assets the release may name
         * @param versions the versions of the releases accepted so far
         * @param problems receives what is wrong with the release
         * @return the release, or {@code null} if its version is unusable
         */
        @Nullable
        ReleaseDefinition check(@NotNull final Context context,
                                @NotNull final Assets assets,
                                @NotNull final Set<SemanticVersion> versions,
                                @NotNull final List<String> problems) {
            SemanticVersion parsed = null;
            if (this.version.length() > ModuleDefinition.MAX_VERSION_LENGTH) {
                problems.add("its version has " + this.version.length() + " characters; a version has at most "
                        + ModuleDefinition.MAX_VERSION_LENGTH);
            } else {
                try {
                    parsed = SemanticVersion.parse(this.version);
                } catch (final IllegalArgumentException exception) {
                    problems.add(Objects.requireNonNull(exception.getMessage()));
                }
            }
            if (parsed != null && !ModuleApi.withoutSnapshot(parsed).equals(parsed)) {
                problems.add("its version is a snapshot; a release is declared in the version it comes out in, "
                        + "such as " + ModuleApi.withoutSnapshot(parsed));
                parsed = null;
            }
            if (parsed != null) {
                final SemanticVersion own = context.version() == null ? null
                        : ModuleApi.withoutSnapshot(context.version());
                if (own != null && parsed.compareTo(own) > 0) {
                    problems.add("it is above the version " + own + " of its owner; a release is declared in the "
                            + "version it comes out in");
                }
                if (versions.contains(parsed)) {
                    problems.add("it is declared more than once; the first declaration is kept");
                }
            }
            LocalDate date = null;
            if (this.dates.size() > 1) {
                problems.add("its date is declared " + this.dates.size() + " times; declare it once");
            } else if (this.dates.size() == 1) {
                try {
                    date = LocalDate.parse(this.dates.getFirst());
                } catch (final DateTimeParseException exception) {
                    problems.add("its date \"" + this.dates.getFirst() + "\" is no ISO date such as 2026-11-28");
                }
            }
            final LocalizedText headline = this.headlines.check("its headline", ReleaseDefinition.MAX_HEADLINE_LENGTH,
                    ".headline(\"What the release is about\")", false, problems);
            final LocalizedText lead = this.leads.check("its lead", LocalizedText.MAX_LENGTH,
                    ".lead(\"What changes for the people who use it\")", false, problems);
            final List<ReleaseEntry> highlights = new ArrayList<>();
            final List<ReleaseEntry> lines = new ArrayList<>();
            final Set<String> ids = new LinkedHashSet<>();
            for (final Entry entry : this.entries) {
                final String what = describe(entry.tier) + " " + entry.id;
                if (!isValidName(entry.id)) {
                    problems.add("the id of " + what + " is invalid; use 1 to " + DocumentType.MAX_NAME_LENGTH
                            + " lower-case letters, digits and single inner hyphens, starting with a letter");
                } else if (!ids.add(entry.id)) {
                    problems.add("the id " + entry.id + " is declared more than once in the release");
                }
                final List<String> entryProblems = new ArrayList<>();
                final ReleaseEntry checked = entry.check(context, assets, entryProblems);
                entryProblems.forEach(problem -> problems.add(what + ": " + problem));
                if (checked != null && entryProblems.isEmpty()) {
                    (entry.tier == ReleaseEntry.Tier.HIGHLIGHT ? highlights : lines).add(checked);
                }
            }
            final long highlightCount = this.count(ReleaseEntry.Tier.HIGHLIGHT);
            final long featureCount = this.count(ReleaseEntry.Tier.FEATURE);
            final long entryCount = this.count(ReleaseEntry.Tier.ENTRY);
            if (this.entries.isEmpty()) {
                problems.add("it declares no highlight, no feature and no entry");
            }
            if (featureCount > ReleaseDefinition.MAX_FEATURES) {
                problems.add("it has " + featureCount + " features; the maximum is " + ReleaseDefinition.MAX_FEATURES
                        + ", so make the others entries");
            }
            if (highlightCount > ReleaseDefinition.MAX_HIGHLIGHTS) {
                problems.add("it has " + highlightCount + " highlights; the maximum is "
                        + ReleaseDefinition.MAX_HIGHLIGHTS + ", so make the others entries");
            }
            if (entryCount > ReleaseDefinition.MAX_ENTRIES) {
                problems.add("it has " + entryCount + " entries; the maximum is " + ReleaseDefinition.MAX_ENTRIES
                        + ", so group small changes into one entry");
            }
            if (parsed != null && parsed.patch() != 0 && highlightCount > 0) {
                problems.add("it is a patch release and has highlights; a patch release never opens the page of "
                        + "news, so make them entries or release a minor version");
            }
            return parsed == null ? null : new ReleaseDefinition(parsed, date, headline, lead, highlights, lines);
        }

        /**
         * Counts the declared entries of one tier.
         *
         * @param tier the tier
         * @return the number declared
         */
        private long count(@NotNull final ReleaseEntry.Tier tier) {
            return this.entries.stream().filter(entry -> entry.tier == tier).count();
        }
    }

    /**
     * Records one highlight or entry.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Entry implements ReleaseEntrySpec {

        /**
         * The release it belongs to.
         */
        @NotNull
        private final Release release;

        /**
         * The kind.
         */
        @NotNull
        private final ChangeKind kind;

        /**
         * The id as declared.
         */
        @NotNull
        private final String id;

        /**
         * How the changelog tells it.
         */
        @NotNull
        private final ReleaseEntry.Tier tier;

        /**
         * The declared titles.
         */
        @NotNull
        private final Texts titles = new Texts();

        /**
         * The declared texts.
         */
        @NotNull
        private final Texts texts = new Texts();

        /**
         * Every declared illustration name.
         */
        @NotNull
        private final List<String> illustrations = new ArrayList<>();

        /**
         * Every declared screenshot name.
         */
        @NotNull
        private final List<String> screenshots = new ArrayList<>();

        /**
         * Every declared demo name.
         */
        @NotNull
        private final List<String> demos = new ArrayList<>();

        /**
         * Every declared clip name.
         */
        @NotNull
        private final List<String> clips = new ArrayList<>();

        /**
         * Every declared frames name.
         */
        @NotNull
        private final List<String> frames = new ArrayList<>();

        /**
         * Every declared area id.
         */
        @NotNull
        private final List<String> areas = new ArrayList<>();

        /**
         * Whether the picture spans the width of the page.
         */
        private boolean wide;

        /**
         * Every declared activity id, in declaration order.
         */
        @NotNull
        private final List<String> activities = new ArrayList<>();

        /**
         * Every declared document type, in declaration order.
         */
        @NotNull
        private final List<DocumentType<?>> types = new ArrayList<>();

        /**
         * Whether the entry is for administrators.
         */
        private boolean administrators;

        /**
         * Whether the entry is for everyone.
         */
        private boolean everyone;

        /**
         * Every declared "Show me" target.
         */
        @NotNull
        private final List<Object> targets = new ArrayList<>();

        /**
         * Every declared documentation address.
         */
        @NotNull
        private final List<String> documentation = new ArrayList<>();

        /**
         * Creates the recorder of a highlight, a feature or an entry.
         *
         * @param release the release
         * @param kind    the kind
         * @param id      the id
         * @param tier    how the changelog tells it
         */
        Entry(@NotNull final Release release,
              @NotNull final ChangeKind kind,
              @NotNull final String id,
              @NotNull final ReleaseEntry.Tier tier) {
            this.release = release;
            this.kind = kind;
            this.id = id;
            this.tier = tier;
        }

        /**
         * Records the title.
         *
         * @param title the title
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec title(@NotNull final String title) {
            ReleaseRecorder.this.guard.run();
            this.titles.defaults.add(Objects.requireNonNull(title, "title"));
            return this;
        }

        /**
         * Records a translation of the title.
         *
         * @param languageTag the tag
         * @param title       the translated title
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec title(@NotNull final String languageTag, @NotNull final String title) {
            ReleaseRecorder.this.guard.run();
            this.titles.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                    Objects.requireNonNull(title, "title")));
            return this;
        }

        /**
         * Records the text.
         *
         * @param text the text
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec text(@NotNull final String text) {
            ReleaseRecorder.this.guard.run();
            this.texts.defaults.add(Objects.requireNonNull(text, "text"));
            return this;
        }

        /**
         * Records a translation of the text.
         *
         * @param languageTag the tag
         * @param text        the translated text
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec text(@NotNull final String languageTag, @NotNull final String text) {
            ReleaseRecorder.this.guard.run();
            this.texts.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                    Objects.requireNonNull(text, "text")));
            return this;
        }

        /**
         * Records the illustration.
         *
         * @param name the illustration name
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec illustration(@NotNull final String name) {
            ReleaseRecorder.this.guard.run();
            this.illustrations.add(Objects.requireNonNull(name, "name"));
            return this;
        }

        /**
         * Records the live demo.
         *
         * @param name the demo name
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec demo(@NotNull final String name) {
            ReleaseRecorder.this.guard.run();
            this.demos.add(Objects.requireNonNull(name, "name"));
            return this;
        }

        /**
         * Records the screenshot.
         *
         * @param name the screenshot name
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec screenshot(@NotNull final String name) {
            ReleaseRecorder.this.guard.run();
            this.screenshots.add(Objects.requireNonNull(name, "name"));
            return this;
        }

        /**
         * Records the clip.
         *
         * @param name the clip name
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec clip(@NotNull final String name) {
            ReleaseRecorder.this.guard.run();
            this.clips.add(Objects.requireNonNull(name, "name"));
            return this;
        }

        /**
         * Records the frames.
         *
         * @param name the name of the frames
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec frames(@NotNull final String name) {
            ReleaseRecorder.this.guard.run();
            this.frames.add(Objects.requireNonNull(name, "name"));
            return this;
        }

        /**
         * Records that the picture spans the width of the page.
         *
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec wide() {
            ReleaseRecorder.this.guard.run();
            this.wide = true;
            return this;
        }

        /**
         * Records the area.
         *
         * @param area the area id
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec in(@NotNull final String area) {
            ReleaseRecorder.this.guard.run();
            this.areas.add(Objects.requireNonNull(area, "area"));
            return this;
        }

        /**
         * Records activities.
         *
         * @param activityIds the activity ids
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec forActivities(@NotNull final String... activityIds) {
            ReleaseRecorder.this.guard.run();
            for (final String activity : Objects.requireNonNull(activityIds, "activityIds")) {
                this.activities.add(Objects.requireNonNull(activity, "activityIds element"));
            }
            return this;
        }

        /**
         * Records document types.
         *
         * @param documentTypes the document types
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec forDocumentTypes(@NotNull final DocumentType<?>... documentTypes) {
            ReleaseRecorder.this.guard.run();
            for (final DocumentType<?> type : Objects.requireNonNull(documentTypes, "types")) {
                this.types.add(Objects.requireNonNull(type, "types element"));
            }
            return this;
        }

        /**
         * Records that the entry is for administrators.
         *
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec forAdministrators() {
            ReleaseRecorder.this.guard.run();
            this.administrators = true;
            return this;
        }

        /**
         * Records that the entry is for everyone.
         *
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec forEveryone() {
            ReleaseRecorder.this.guard.run();
            this.everyone = true;
            return this;
        }

        /**
         * Records a document type as the "Show me" target.
         *
         * @param type the document type
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec opens(@NotNull final DocumentType<?> type) {
            ReleaseRecorder.this.guard.run();
            this.targets.add(Objects.requireNonNull(type, "type"));
            return this;
        }

        /**
         * Records a place as the "Show me" target.
         *
         * @param place the place name
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec opensPlace(@NotNull final String place) {
            ReleaseRecorder.this.guard.run();
            this.targets.add(Objects.requireNonNull(place, "place"));
            return this;
        }

        /**
         * Records one of Parison's places as the "Show me" target.
         *
         * @param place the place
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec opens(@NotNull final ParisonPlace place) {
            ReleaseRecorder.this.guard.run();
            this.targets.add(Objects.requireNonNull(place, "place"));
            return this;
        }

        /**
         * Records the documentation address.
         *
         * @param url the address
         * @return this recorder
         */
        @NotNull
        @Override
        public ReleaseEntrySpec documentation(@NotNull final String url) {
            ReleaseRecorder.this.guard.run();
            this.documentation.add(Objects.requireNonNull(url, "url"));
            return this;
        }

        /**
         * Returns the release.
         *
         * @return the recorder of the release
         */
        @NotNull
        @Override
        public ReleaseSpec and() {
            ReleaseRecorder.this.guard.run();
            return this.release;
        }

        /**
         * Checks the highlight, feature or entry.
         *
         * @param context  what the rest of the declaration declares
         * @param assets   the checked assets it may name
         * @param problems receives what is wrong
         * @return the checked entry, or {@code null} if a required part is missing
         */
        @Nullable
        ReleaseEntry check(@NotNull final Context context,
                           @NotNull final Assets assets,
                           @NotNull final List<String> problems) {
            final boolean story = this.tier != ReleaseEntry.Tier.ENTRY;
            if (this.tier == ReleaseEntry.Tier.HIGHLIGHT && this.kind != ChangeKind.NEW
                    && this.kind != ChangeKind.IMPROVED) {
                problems.add("a highlight is NEW or IMPROVED, not " + this.kind + "; declare it with entry(...)");
            }
            if (this.tier == ReleaseEntry.Tier.FEATURE && this.kind != ChangeKind.NEW
                    && this.kind != ChangeKind.IMPROVED && this.kind != ChangeKind.CHANGED) {
                problems.add("a feature is NEW, IMPROVED or CHANGED, not " + this.kind + "; declare it with "
                        + "entry(...)");
            }
            final LocalizedText text = this.texts.check("the text", LocalizedText.MAX_LENGTH,
                    ".text(\"What people can do now\")", true, problems);
            final LocalizedText title = this.titles.check("the title", ReleaseEntry.MAX_TITLE_LENGTH,
                    ".title(\"What changed, in a few words\")", story, problems);
            final String illustration = this.picture("an illustration", this.illustrations, context.illustrations(),
                    problems);
            final String screenshot = this.picture("a screenshot", this.screenshots,
                    assets.screenshots().keySet(), problems);
            final String clip = this.picture("a clip", this.clips, assets.clips(), problems);
            final String sequence = this.picture("frames", this.frames, assets.frames(), problems);
            if (!this.clips.isEmpty() && !this.frames.isEmpty()) {
                problems.add("it names a clip and frames; name one of them");
            }
            if (this.wide && !story) {
                problems.add("an entry has no picture to make wide; only a highlight or a feature is wide()");
            }
            String area = null;
            if (this.areas.size() > 1) {
                problems.add("it names " + this.areas.size() + " areas; name one");
            } else if (this.areas.size() == 1 && !assets.areas().contains(this.areas.getFirst())) {
                problems.add("it names the area \"" + this.areas.getFirst() + "\", which is not declared or is left "
                        + "out; declare it with area(\"" + this.areas.getFirst() + "\")");
            } else if (this.areas.size() == 1) {
                area = this.areas.getFirst();
            }
            String demo = null;
            if (!this.demos.isEmpty() && !story) {
                problems.add("an entry has no demo; only a highlight or a feature plays one");
            } else if (!this.demos.isEmpty() && this.illustrations.isEmpty()) {
                problems.add("it names a demo but no illustration; the illustration is what people see where the "
                        + "demo cannot run, so declare one with illustration(...)");
            } else {
                demo = DemoNames.check("it", this.demos, problems);
            }
            final List<String> activityIds = new ArrayList<>();
            for (final String activity : this.activities) {
                if (!context.activities().contains(activity)) {
                    problems.add("it names the activity \"" + activity + "\", which "
                            + (context.module() == null ? "Parison does not declare" : "the module does not declare"));
                } else if (activityIds.contains(activity)) {
                    problems.add("it names the activity " + activity + " more than once");
                } else {
                    activityIds.add(activity);
                }
            }
            final List<String> typeNames = new ArrayList<>();
            for (final DocumentType<?> type : this.types) {
                if (!this.declared(context, type, problems)) {
                    continue;
                }
                if (typeNames.contains(type.name())) {
                    problems.add("it names the document type " + type.id() + " more than once");
                } else {
                    typeNames.add(type.name());
                }
            }
            if (this.everyone && (!this.activities.isEmpty() || !this.types.isEmpty() || this.administrators)) {
                problems.add("forEveryone() reaches everyone already; name no other audience with it");
            }
            final ReleaseAudience audience = new ReleaseAudience(activityIds, typeNames, this.administrators,
                    this.everyone);
            if (this.kind == ChangeKind.ACTION_NEEDED && this.activities.isEmpty() && this.types.isEmpty()
                    && !this.administrators && !this.everyone) {
                problems.add("an ACTION_NEEDED entry names whom it concerns; add forAdministrators() or another "
                        + "audience");
            }
            if (this.tier == ReleaseEntry.Tier.HIGHLIGHT && this.administrators && this.activities.isEmpty()
                    && this.types.isEmpty()) {
                problems.add("a highlight for administrators alone reaches no page of news; make it an entry");
            }
            final ReleaseTarget target = this.target(context, problems);
            final List<URI> addresses = new ArrayList<>();
            if (this.documentation.size() > ReleaseEntry.MAX_LINKS) {
                problems.add("it declares " + this.documentation.size() + " documentation addresses; the maximum is "
                        + ReleaseEntry.MAX_LINKS);
            }
            for (final String url : this.documentation) {
                final URI address = ReleaseRecorder.documentation(url, problems);
                if (address != null && addresses.contains(address)) {
                    problems.add("it declares the documentation address " + url + " more than once");
                } else if (address != null) {
                    addresses.add(address);
                }
            }
            if (screenshot != null && title != null) {
                final ScreenshotDefinition shot = assets.screenshots().get(screenshot);
                if (shot != null && sameText(shot.alt().text(), title.text())) {
                    problems.add("the alternative text of screenshot " + screenshot + " repeats the title; say what "
                            + "the picture shows instead");
                }
            }
            if (text == null || (story && title == null)) {
                return null;
            }
            return new ReleaseEntry(this.id, this.kind, this.tier, title, text, new String[] {illustration, screenshot,
                demo, clip, sequence}, this.wide, area, audience, target, addresses);
        }

        /**
         * Checks the declared picture of one kind.
         *
         * @param what     the kind with its article, such as {@code a screenshot}, or {@code frames}
         * @param declared the names the entry declares
         * @param known    the names the owner declares
         * @param problems receives what is wrong
         * @return the name, or {@code null} if none is declared or it is wrong
         */
        @Nullable
        private String picture(@NotNull final String what,
                               @NotNull final List<String> declared,
                               @NotNull final Set<String> known,
                               @NotNull final List<String> problems) {
            if (declared.isEmpty()) {
                return null;
            }
            final String kind = what.startsWith("an ") ? what.substring(3) : what.startsWith("a ")
                    ? what.substring(2) : what;
            if (this.tier == ReleaseEntry.Tier.ENTRY) {
                problems.add("an entry has no " + kind + "; only a highlight or a feature shows a picture");
                return null;
            }
            if (declared.size() > 1) {
                problems.add("it names " + declared.size() + " " + ("frames".equals(kind) ? "frame sequences"
                        : kind + "s") + "; name one");
                return null;
            }
            final String name = declared.getFirst();
            if (!known.contains(name)) {
                problems.add("it names the " + kind + " \"" + name + "\", which is not declared or is left out; "
                        + "declare " + ("frames".equals(kind) ? "them" : "it") + " with " + kind + "(\"" + name
                        + "\")");
                return null;
            }
            return name;
        }

        /**
         * Tells whether a document type is one the owner declares, and records a problem if it is not.
         *
         * @param context  what the rest of the declaration declares
         * @param type     the document type
         * @param problems receives what is wrong
         * @return {@code true} if the owner declares the type
         */
        private boolean declared(@NotNull final Context context,
                                 @NotNull final DocumentType<?> type,
                                 @NotNull final List<String> problems) {
            if (context.module() == null || !type.module().equals(context.module())) {
                problems.add("it names the document type " + type.id() + ", which belongs to another module");
                return false;
            }
            if (!type.equals(context.types().get(type.name()))) {
                problems.add("it names the document type " + type.id() + ", which the module does not declare");
                return false;
            }
            return true;
        }

        /**
         * Checks the declared "Show me" target.
         *
         * @param context  what the rest of the declaration declares
         * @param problems receives what is wrong
         * @return the target, or {@code null} if none is declared or it is wrong
         */
        @Nullable
        private ReleaseTarget target(@NotNull final Context context, @NotNull final List<String> problems) {
            if (this.targets.isEmpty()) {
                return null;
            }
            if (this.targets.size() > 1) {
                problems.add("it declares " + this.targets.size() + " places to show; declare one");
                return null;
            }
            final Object target = this.targets.getFirst();
            if (target instanceof final DocumentType<?> type) {
                return this.declared(context, type, problems) ? new ReleaseTarget(ReleaseTarget.Kind.DOCUMENT_TYPE,
                        type.name()) : null;
            }
            if (target instanceof final ParisonPlace parisonPlace) {
                if (parisonPlace.scope() == ParisonPlace.Scope.SERVER && !this.administrators) {
                    problems.add("it opens ParisonPlace." + parisonPlace.name() + ", a place of the server that only "
                            + "administrators can open; add forAdministrators() to the audience or open another place");
                    return null;
                }
                return new ReleaseTarget(ReleaseTarget.Kind.PARISON_PLACE, parisonPlace.placeName());
            }
            final String place = (String) target;
            if (context.module() == null) {
                problems.add("it opens the place \"" + place + "\" by name, but Parison has no places of a module; "
                        + "open one of its own with " + ParisonPlace.byName(place).map(known -> "opens(ParisonPlace."
                        + known.name() + ")").orElse("opens(ParisonPlace)"));
                return null;
            }
            if (!isValidName(place)) {
                problems.add("the place \"" + place + "\" is no place name; use lower-case letters, digits and "
                        + "single inner hyphens, starting with a letter");
                return null;
            }
            return new ReleaseTarget(ReleaseTarget.Kind.PLACE, place);
        }
    }

    /**
     * Records one screenshot.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Shot implements ScreenshotSpec {

        /**
         * The name as declared.
         */
        @NotNull
        private final String name;

        /**
         * The declared alternative texts.
         */
        @NotNull
        private final Texts alt = new Texts();

        /**
         * Whether a dark variant is declared.
         */
        private boolean dark;

        /**
         * Every declared language, in declaration order.
         */
        @NotNull
        private final List<String> languages = new ArrayList<>();

        /**
         * Creates the recorder of a screenshot.
         *
         * @param name the name
         */
        Shot(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Records the alternative text.
         *
         * @param text the text
         * @return this recorder
         */
        @NotNull
        @Override
        public ScreenshotSpec alt(@NotNull final String text) {
            ReleaseRecorder.this.guard.run();
            this.alt.defaults.add(Objects.requireNonNull(text, "text"));
            return this;
        }

        /**
         * Records a translation of the alternative text.
         *
         * @param languageTag the tag
         * @param text        the translated text
         * @return this recorder
         */
        @NotNull
        @Override
        public ScreenshotSpec alt(@NotNull final String languageTag, @NotNull final String text) {
            ReleaseRecorder.this.guard.run();
            this.alt.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                    Objects.requireNonNull(text, "text")));
            return this;
        }

        /**
         * Records the dark variant.
         *
         * @return this recorder
         */
        @NotNull
        @Override
        public ScreenshotSpec dark() {
            ReleaseRecorder.this.guard.run();
            this.dark = true;
            return this;
        }

        /**
         * Records languages.
         *
         * @param languageTags the tags
         * @return this recorder
         */
        @NotNull
        @Override
        public ScreenshotSpec languages(@NotNull final String... languageTags) {
            ReleaseRecorder.this.guard.run();
            for (final String tag : Objects.requireNonNull(languageTags, "languageTags")) {
                this.languages.add(Objects.requireNonNull(tag, "languageTags element"));
            }
            return this;
        }
    }

    /**
     * Records one clip.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Film implements ClipSpec {

        /**
         * The name as declared.
         */
        @NotNull
        private final String name;

        /**
         * The declared alternative texts.
         */
        @NotNull
        private final Texts alt = new Texts();

        /**
         * The declared transcripts.
         */
        @NotNull
        private final Texts transcript = new Texts();

        /**
         * Whether a dark variant is declared.
         */
        private boolean dark;

        /**
         * Every declared language, in declaration order.
         */
        @NotNull
        private final List<String> languages = new ArrayList<>();

        /**
         * Creates the recorder of a clip.
         *
         * @param name the name
         */
        Film(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Records the alternative text.
         *
         * @param text the text
         * @return this recorder
         */
        @NotNull
        @Override
        public ClipSpec alt(@NotNull final String text) {
            ReleaseRecorder.this.guard.run();
            this.alt.defaults.add(Objects.requireNonNull(text, "text"));
            return this;
        }

        /**
         * Records a translation of the alternative text.
         *
         * @param languageTag the tag
         * @param text        the translated text
         * @return this recorder
         */
        @NotNull
        @Override
        public ClipSpec alt(@NotNull final String languageTag, @NotNull final String text) {
            ReleaseRecorder.this.guard.run();
            this.alt.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                    Objects.requireNonNull(text, "text")));
            return this;
        }

        /**
         * Records the transcript.
         *
         * @param text the transcript
         * @return this recorder
         */
        @NotNull
        @Override
        public ClipSpec transcript(@NotNull final String text) {
            ReleaseRecorder.this.guard.run();
            this.transcript.defaults.add(Objects.requireNonNull(text, "text"));
            return this;
        }

        /**
         * Records a translation of the transcript.
         *
         * @param languageTag the tag
         * @param text        the translated transcript
         * @return this recorder
         */
        @NotNull
        @Override
        public ClipSpec transcript(@NotNull final String languageTag, @NotNull final String text) {
            ReleaseRecorder.this.guard.run();
            this.transcript.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                    Objects.requireNonNull(text, "text")));
            return this;
        }

        /**
         * Records the dark variant.
         *
         * @return this recorder
         */
        @NotNull
        @Override
        public ClipSpec dark() {
            ReleaseRecorder.this.guard.run();
            this.dark = true;
            return this;
        }

        /**
         * Records languages.
         *
         * @param languageTags the tags
         * @return this recorder
         */
        @NotNull
        @Override
        public ClipSpec languages(@NotNull final String... languageTags) {
            ReleaseRecorder.this.guard.run();
            for (final String tag : Objects.requireNonNull(languageTags, "languageTags")) {
                this.languages.add(Objects.requireNonNull(tag, "languageTags element"));
            }
            return this;
        }
    }

    /**
     * Records one frame sequence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Sequence implements FramesSpec {

        /**
         * The name as declared.
         */
        @NotNull
        private final String name;

        /**
         * Every declared frame, in order.
         */
        @NotNull
        private final List<Frame> frames = new ArrayList<>();

        /**
         * Creates the recorder of a frame sequence.
         *
         * @param name the name
         */
        Sequence(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Records the next frame.
         *
         * @param screenshot the screenshot name
         * @return the recorder of the frame
         */
        @NotNull
        @Override
        public FrameSpec frame(@NotNull final String screenshot) {
            ReleaseRecorder.this.guard.run();
            final Frame frame = new Frame(this, Objects.requireNonNull(screenshot, "screenshot"));
            this.frames.add(frame);
            return frame;
        }
    }

    /**
     * Records one frame of a sequence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Frame implements FrameSpec {

        /**
         * The sequence it belongs to.
         */
        @NotNull
        private final Sequence sequence;

        /**
         * The screenshot name as declared.
         */
        @NotNull
        private final String screenshot;

        /**
         * The declared captions.
         */
        @NotNull
        private final Texts captions = new Texts();

        /**
         * Creates the recorder of a frame.
         *
         * @param sequence   the sequence
         * @param screenshot the screenshot name
         */
        Frame(@NotNull final Sequence sequence, @NotNull final String screenshot) {
            this.sequence = sequence;
            this.screenshot = screenshot;
        }

        /**
         * Records the caption.
         *
         * @param caption the caption
         * @return this recorder
         */
        @NotNull
        @Override
        public FrameSpec caption(@NotNull final String caption) {
            ReleaseRecorder.this.guard.run();
            this.captions.defaults.add(Objects.requireNonNull(caption, "caption"));
            return this;
        }

        /**
         * Records a translation of the caption.
         *
         * @param languageTag the tag
         * @param caption     the translated caption
         * @return this recorder
         */
        @NotNull
        @Override
        public FrameSpec caption(@NotNull final String languageTag, @NotNull final String caption) {
            ReleaseRecorder.this.guard.run();
            this.captions.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                    Objects.requireNonNull(caption, "caption")));
            return this;
        }

        /**
         * Returns the sequence.
         *
         * @return the recorder of the sequence
         */
        @NotNull
        @Override
        public FramesSpec and() {
            ReleaseRecorder.this.guard.run();
            return this.sequence;
        }
    }

    /**
     * Records one area.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Area implements AreaSpec {

        /**
         * The id as declared.
         */
        @NotNull
        private final String id;

        /**
         * The declared names.
         */
        @NotNull
        private final Texts names = new Texts();

        /**
         * Creates the recorder of an area.
         *
         * @param id the id
         */
        Area(@NotNull final String id) {
            this.id = id;
        }

        /**
         * Records the name.
         *
         * @param name the name
         * @return this recorder
         */
        @NotNull
        @Override
        public AreaSpec name(@NotNull final String name) {
            ReleaseRecorder.this.guard.run();
            this.names.defaults.add(Objects.requireNonNull(name, "name"));
            return this;
        }

        /**
         * Records a translation of the name.
         *
         * @param languageTag the tag
         * @param name        the translated name
         * @return this recorder
         */
        @NotNull
        @Override
        public AreaSpec name(@NotNull final String languageTag, @NotNull final String name) {
            ReleaseRecorder.this.guard.run();
            this.names.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                    Objects.requireNonNull(name, "name")));
            return this;
        }
    }
}
