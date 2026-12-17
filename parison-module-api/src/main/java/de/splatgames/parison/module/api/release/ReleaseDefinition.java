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
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One checked release: its version, its date, its headline and lead, its highlights, its features and its entries.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseSpec
 * @see ReleaseNotes#releases()
 */
public final class ReleaseDefinition {

    /**
     * The most highlights one release has.
     */
    public static final int MAX_HIGHLIGHTS = 3;

    /**
     * The most features one release has.
     */
    public static final int MAX_FEATURES = 6;

    /**
     * The most entries one release has besides its highlights and features.
     */
    public static final int MAX_ENTRIES = 24;

    /**
     * The maximum number of characters of a headline and of each of its translations.
     */
    public static final int MAX_HEADLINE_LENGTH = 80;

    /**
     * The most releases kept of one owner; the newest are kept.
     */
    public static final int MAX_RELEASES = 64;

    /**
     * The version.
     */
    @NotNull
    private final SemanticVersion version;

    /**
     * The date, or {@code null} if none is declared.
     */
    @Nullable
    private final LocalDate date;

    /**
     * The headline, or {@code null} if none is declared.
     */
    @Nullable
    private final LocalizedText headline;

    /**
     * The lead, or {@code null} if none is declared.
     */
    @Nullable
    private final LocalizedText lead;

    /**
     * The highlights in declaration order.
     */
    @NotNull
    private final List<ReleaseEntry> highlights;

    /**
     * The features and entries in declaration order.
     */
    @NotNull
    private final List<ReleaseEntry> entries;

    /**
     * Creates a release from checked parts.
     *
     * @param version    the version
     * @param date       the date, or {@code null}
     * @param headline   the headline, or {@code null}
     * @param lead       the lead, or {@code null}
     * @param highlights the highlights in declaration order
     * @param entries    the features and entries in declaration order
     */
    ReleaseDefinition(@NotNull final SemanticVersion version,
                      @Nullable final LocalDate date,
                      @Nullable final LocalizedText headline,
                      @Nullable final LocalizedText lead,
                      @NotNull final List<ReleaseEntry> highlights,
                      @NotNull final List<ReleaseEntry> entries) {
        this.version = Objects.requireNonNull(version, "version");
        this.date = date;
        this.headline = headline;
        this.lead = lead;
        this.highlights = List.copyOf(highlights);
        this.entries = List.copyOf(entries);
    }

    /**
     * Returns the version.
     *
     * @return the version, at most the owner's own
     */
    @NotNull
    public SemanticVersion version() {
        return this.version;
    }

    /**
     * Returns the day the release came out.
     *
     * @return the date, or empty if the release declares none
     */
    @NotNull
    public Optional<LocalDate> date() {
        return Optional.ofNullable(this.date);
    }

    /**
     * Returns the headline, what the release is about in a few words.
     *
     * @return the headline, or empty if the release declares none; the changelog then names the release by its owner
     *         and version
     */
    @NotNull
    public Optional<LocalizedText> headline() {
        return Optional.ofNullable(this.headline);
    }

    /**
     * Returns the lead, one or two sentences under the headline.
     *
     * @return the lead, or empty if the release declares none
     */
    @NotNull
    public Optional<LocalizedText> lead() {
        return Optional.ofNullable(this.lead);
    }

    /**
     * Returns the highlights.
     *
     * @return the highlights in declaration order, at most {@value #MAX_HIGHLIGHTS}; empty for a patch release
     */
    @NotNull
    @Unmodifiable
    public List<ReleaseEntry> highlights() {
        return this.highlights;
    }

    /**
     * Returns the features and the entries: everything of the release besides its highlights, which never opens the
     * page of news.
     *
     * @return the features and entries in declaration order, at most {@value #MAX_FEATURES} features and
     *         {@value #MAX_ENTRIES} entries
     */
    @NotNull
    @Unmodifiable
    public List<ReleaseEntry> entries() {
        return this.entries;
    }

    /**
     * Returns the features alone.
     *
     * @return the features in declaration order, at most {@value #MAX_FEATURES}
     */
    @NotNull
    @Unmodifiable
    public List<ReleaseEntry> features() {
        return this.entries.stream().filter(ReleaseEntry::feature).toList();
    }

    /**
     * Returns the highlights, the features and the entries together.
     *
     * @return the highlights, then the features and entries, each in declaration order
     */
    @NotNull
    @Unmodifiable
    public List<ReleaseEntry> all() {
        final List<ReleaseEntry> all = new ArrayList<>(this.highlights);
        all.addAll(this.entries);
        return List.copyOf(all);
    }

    /**
     * Returns one highlight, feature or entry.
     *
     * @param id the id of the highlight, feature or entry
     * @return it, or empty if the release has none of that id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<ReleaseEntry> entry(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.all().stream().filter(entry -> entry.id().equals(id)).findFirst();
    }

    /**
     * Tells whether the release is a patch release, one that never opens the page of news.
     *
     * @return {@code true} if the patch number of the version is not zero
     */
    public boolean patch() {
        return this.version.patch() != 0;
    }

    /**
     * Describes the release by version and size.
     *
     * @return for example {@code ReleaseDefinition[1.1.0, 1 highlight, 2 entries]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ReleaseDefinition[" + this.version + ", " + this.highlights.size()
                + (this.highlights.size() == 1 ? " highlight, " : " highlights, ") + this.entries.size()
                + (this.entries.size() == 1 ? " entry]" : " entries]");
    }
}
