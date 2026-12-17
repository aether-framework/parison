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

package de.splatgames.parison.server.platform.releases.service;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleApi;
import de.splatgames.parison.module.api.media.Clip;
import de.splatgames.parison.module.api.media.ClipDefinition;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.media.ScreenshotDefinition;
import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseNotes;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One owner of releases as the server runs it: Parison itself, the owner {@value #SHELL}, or an active module.
 *
 * <p>Both kinds are handled alike from here on: the same checked {@link ReleaseNotes}, the same pictures, the same
 * audience rule. What differs is only what the declaration could name, which is already checked.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id            {@value #SHELL} or the module id
 * @param name          the owner's name: {@code Parison}, or the module's display name with its translations
 * @param version       the owner's version as declared, a {@code -SNAPSHOT} marker included
 * @param notes         the checked release notes
 * @param illustrations the checked illustration files by name
 * @param screenshots   the checked screenshot files by name, each with its variants
 * @param activities    the areas of each of the owner's activities, by activity id, as document type names; empty for
 *                      Parison
 * @param dataVersions  the current data version of each of the owner's document types, by type name, sorted; empty
 *                      for Parison
 * @param files         the screenshot files by their file name in {@code META-INF/parison/screenshots/}, each with
 *                      the start of its SHA-256 hash, which names its content in its address
 * @param clips         the checked clip files by name, each with its variants
 * @param clipFiles     the clip files and their posters by their file name in {@code META-INF/parison/clips/}, each
 *                      with the start of its SHA-256 hash
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReleaseOwner(@NotNull String id,
                           @NotNull LocalizedText name,
                           @NotNull SemanticVersion version,
                           @NotNull ReleaseNotes notes,
                           @NotNull @Unmodifiable Map<String, Illustration> illustrations,
                           @NotNull @Unmodifiable Map<String, List<Screenshot>> screenshots,
                           @NotNull @Unmodifiable Map<String, Set<String>> activities,
                           @NotNull @Unmodifiable Map<String, Integer> dataVersions,
                           @NotNull @Unmodifiable Map<String, File> files,
                           @NotNull @Unmodifiable Map<String, List<Clip>> clips,
                           @NotNull @Unmodifiable Map<String, ClipFile> clipFiles) {

    /**
     * The owner id of Parison itself. No module has it: module ids have at least two segments.
     */
    public static final String SHELL = "shell";

    /**
     * Validates the components and copies the maps.
     *
     * @throws NullPointerException if a component is or contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ReleaseOwner {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(notes, "notes");
        illustrations = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(illustrations,
                "illustrations")));
        final Map<String, List<Screenshot>> shots = new LinkedHashMap<>();
        Objects.requireNonNull(screenshots, "screenshots").forEach((key, variants) -> shots.put(key,
                List.copyOf(variants)));
        screenshots = Collections.unmodifiableMap(shots);
        final Map<String, Set<String>> areas = new LinkedHashMap<>();
        Objects.requireNonNull(activities, "activities").forEach((key, types) -> areas.put(key, Set.copyOf(types)));
        activities = Collections.unmodifiableMap(areas);
        dataVersions = Collections.unmodifiableSortedMap(new TreeMap<>(Objects.requireNonNull(dataVersions,
                "dataVersions")));
        files = Map.copyOf(Objects.requireNonNull(files, "files"));
        final Map<String, List<Clip>> films = new LinkedHashMap<>();
        Objects.requireNonNull(clips, "clips").forEach((key, variants) -> films.put(key, List.copyOf(variants)));
        clips = Collections.unmodifiableMap(films);
        clipFiles = Map.copyOf(Objects.requireNonNull(clipFiles, "clipFiles"));
    }

    /**
     * Builds an owner and the addresses of its screenshot and clip files.
     *
     * @param id            {@value #SHELL} or the module id
     * @param name          the owner's name
     * @param version       the owner's version as declared
     * @param notes         the checked release notes
     * @param illustrations the checked illustration files by name
     * @param screenshots   the checked screenshot files by name
     * @param clips         the checked clip files by name
     * @param activities    the areas of each activity by activity id
     * @param dataVersions  the current data version of each document type by name
     * @return the owner
     * @throws NullPointerException if an argument is or contains {@code null}
     */
    @NotNull
    public static ReleaseOwner of(@NotNull final String id,
                                  @NotNull final LocalizedText name,
                                  @NotNull final SemanticVersion version,
                                  @NotNull final ReleaseNotes notes,
                                  @NotNull final Map<String, Illustration> illustrations,
                                  @NotNull final Map<String, List<Screenshot>> screenshots,
                                  @NotNull final Map<String, List<Clip>> clips,
                                  @NotNull final Map<String, Set<String>> activities,
                                  @NotNull final Map<String, Integer> dataVersions) {
        final Map<String, File> files = new LinkedHashMap<>();
        for (final List<Screenshot> variants : screenshots.values()) {
            for (final Screenshot screenshot : variants) {
                final String fileName = screenshot.entry().substring(ScreenshotDefinition.DIRECTORY.length());
                files.put(fileName, new File(screenshot, tag(screenshot.bytes())));
            }
        }
        final Map<String, ClipFile> clipFiles = new LinkedHashMap<>();
        for (final List<Clip> variants : clips.values()) {
            for (final Clip clip : variants) {
                clipFiles.put(clip.entry().substring(ClipDefinition.DIRECTORY.length()), new ClipFile(clip, false,
                        tag(clip.bytes())));
                clipFiles.put(clip.posterEntry().substring(ClipDefinition.DIRECTORY.length()), new ClipFile(clip, true,
                        tag(clip.posterBytes())));
            }
        }
        return new ReleaseOwner(id, name, version, notes, illustrations, screenshots, activities, dataVersions,
                files, clips, clipFiles);
    }

    /**
     * Returns the version news is told up to: the declared version without its snapshot marker.
     *
     * @return for example {@code 0.1.0} for {@code 0.1.0-SNAPSHOT}
     */
    @NotNull
    public SemanticVersion installed() {
        return ModuleApi.withoutSnapshot(this.version);
    }

    /**
     * Tells whether the owner is Parison itself.
     *
     * @return {@code true} for {@value #SHELL}
     */
    public boolean shell() {
        return SHELL.equals(this.id);
    }

    /**
     * Returns the address of a screenshot file, which changes with its content.
     *
     * @param screenshot one of the owner's checked screenshot files
     * @return {@code /api/v1/releases/<owner>/screenshots/<file>?v=<hash>}
     */
    @NotNull
    public String url(@NotNull final Screenshot screenshot) {
        final String fileName = screenshot.entry().substring(ScreenshotDefinition.DIRECTORY.length());
        final File file = this.files.get(fileName);
        return "/api/v1/releases/" + this.id + "/screenshots/" + fileName + (file == null ? "" : "?v=" + file.tag());
    }

    /**
     * Returns the address of a clip file or of its poster, which changes with its content.
     *
     * @param clip   one of the owner's checked clip files
     * @param poster whether the address is the poster's
     * @return {@code /api/v1/releases/<owner>/clips/<file>?v=<hash>}
     */
    @NotNull
    public String url(@NotNull final Clip clip, final boolean poster) {
        final String fileName = (poster ? clip.posterEntry() : clip.entry())
                .substring(ClipDefinition.DIRECTORY.length());
        final ClipFile file = this.clipFiles.get(fileName);
        return "/api/v1/releases/" + this.id + "/clips/" + fileName + (file == null ? "" : "?v=" + file.tag());
    }

    /**
     * Returns the start of a hash of some bytes, enough to tell two files apart.
     *
     * @param bytes the bytes
     * @return 16 lower-case hexadecimal digits of their SHA-256 hash
     */
    @NotNull
    static String tag(@NotNull final byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).substring(0, 16);
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The Java runtime offers no SHA-256", exception);
        }
    }

    /**
     * Returns the releases of the owner.
     *
     * @return the releases, newest first
     */
    @NotNull
    @Unmodifiable
    public List<ReleaseDefinition> releases() {
        return this.notes.releases();
    }

    /**
     * One served screenshot file.
     *
     * @param screenshot the checked file
     * @param tag        the start of its SHA-256 hash
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record File(@NotNull Screenshot screenshot, @NotNull String tag) {
    }

    /**
     * One served clip file or poster.
     *
     * @param clip   the checked clip
     * @param poster whether the file is the clip's poster
     * @param tag    the start of the file's SHA-256 hash
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ClipFile(@NotNull Clip clip, boolean poster, @NotNull String tag) {

        /**
         * Returns the file's bytes.
         *
         * @return a copy of the clip's or the poster's bytes
         */
        @NotNull
        public byte[] bytes() {
            return this.poster ? this.clip.posterBytes() : this.clip.bytes();
        }

        /**
         * Returns the media type the file is served with.
         *
         * @return for example {@code video/webm} or {@code image/webp}
         */
        @NotNull
        public String mediaType() {
            return this.poster ? this.clip.posterFormat().mediaType() : this.clip.format().mediaType();
        }
    }
}
