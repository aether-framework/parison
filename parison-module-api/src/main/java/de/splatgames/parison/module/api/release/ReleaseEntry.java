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
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One checked highlight, feature or entry of a release.
 *
 * <p>Its {@linkplain #tier() tier} says how the changelog tells it: a {@linkplain Tier#HIGHLIGHT highlight} and a
 * {@linkplain Tier#FEATURE feature} have a title and may have pictures, a clip or frames; an
 * {@linkplain Tier#ENTRY entry} may have a title and has no picture. All have a text, an audience, optionally an area,
 * a "Show me" target and up to {@value #MAX_LINKS} documentation links.
 * {@link ReleaseEntrySpec} lists the rules the declaration followed.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseDefinition
 * @see ReleaseEntrySpec
 */
public final class ReleaseEntry {

    /**
     * The maximum number of characters of a title and of each of its translations.
     */
    public static final int MAX_TITLE_LENGTH = 80;

    /**
     * The maximum number of characters of a documentation address.
     */
    public static final int MAX_DOCUMENTATION_LENGTH = 300;

    /**
     * The most documentation addresses one entry has.
     */
    public static final int MAX_LINKS = 3;

    /**
     * The id, unique in the release.
     */
    @NotNull
    private final String id;

    /**
     * The kind of change.
     */
    @NotNull
    private final ChangeKind kind;

    /**
     * How the changelog tells the entry.
     */
    @NotNull
    private final Tier tier;

    /**
     * The title, or {@code null} for an entry without one.
     */
    @Nullable
    private final LocalizedText title;

    /**
     * The text.
     */
    @NotNull
    private final LocalizedText text;

    /**
     * The name of the illustration a highlight shows, or {@code null}.
     */
    @Nullable
    private final String illustration;

    /**
     * The name of the screenshot a highlight shows, or {@code null}.
     */
    @Nullable
    private final String screenshot;

    /**
     * The name of the live demo a highlight plays, or {@code null}.
     */
    @Nullable
    private final String demo;

    /**
     * The name of the clip it plays, or {@code null}.
     */
    @Nullable
    private final String clip;

    /**
     * The name of the frames it shows, or {@code null}.
     */
    @Nullable
    private final String frames;

    /**
     * Whether its picture spans the width of the page.
     */
    private final boolean wide;

    /**
     * The id of the area it belongs to, or {@code null}.
     */
    @Nullable
    private final String area;

    /**
     * Whom the entry concerns.
     */
    @NotNull
    private final ReleaseAudience audience;

    /**
     * Where "Show me" leads, or {@code null}.
     */
    @Nullable
    private final ReleaseTarget opens;

    /**
     * The documentation addresses in declaration order.
     */
    @NotNull
    private final List<URI> documentation;

    /**
     * Creates an entry from checked parts.
     *
     * @param id            the id
     * @param kind          the kind
     * @param tier          how the changelog tells it
     * @param title         the title, or {@code null}
     * @param text          the text
     * @param pictures      the names of its illustration, screenshot, live demo, clip and frames, in this order, each
     *                      {@code null} if it has none
     * @param wide          whether its picture spans the width of the page
     * @param area          the id of its area, or {@code null}
     * @param audience      the audience
     * @param opens         the "Show me" target, or {@code null}
     * @param documentation the documentation addresses in declaration order
     */
    ReleaseEntry(@NotNull final String id,
                 @NotNull final ChangeKind kind,
                 @NotNull final Tier tier,
                 @Nullable final LocalizedText title,
                 @NotNull final LocalizedText text,
                 @NotNull final String[] pictures,
                 final boolean wide,
                 @Nullable final String area,
                 @NotNull final ReleaseAudience audience,
                 @Nullable final ReleaseTarget opens,
                 @NotNull final List<URI> documentation) {
        this.id = Objects.requireNonNull(id, "id");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.title = title;
        this.text = Objects.requireNonNull(text, "text");
        this.illustration = pictures[0];
        this.screenshot = pictures[1];
        this.demo = pictures[2];
        this.clip = pictures[3];
        this.frames = pictures[4];
        this.wide = wide;
        this.area = area;
        this.audience = Objects.requireNonNull(audience, "audience");
        this.opens = opens;
        this.documentation = List.copyOf(documentation);
    }

    /**
     * Returns the id.
     *
     * @return the id, unique in the release, for example {@code paint-bucket}
     */
    @NotNull
    public String id() {
        return this.id;
    }

    /**
     * Returns the kind of change.
     *
     * @return the kind; {@link ChangeKind#NEW} or {@link ChangeKind#IMPROVED} for a highlight
     */
    @NotNull
    public ChangeKind kind() {
        return this.kind;
    }

    /**
     * Returns how the changelog tells the entry.
     *
     * @return the tier
     */
    @NotNull
    public Tier tier() {
        return this.tier;
    }

    /**
     * Tells whether the entry is a highlight.
     *
     * @return {@code true} for a highlight, {@code false} for a feature or a line of the changelog
     */
    public boolean highlight() {
        return this.tier == Tier.HIGHLIGHT;
    }

    /**
     * Tells whether the entry is a feature.
     *
     * @return {@code true} for a feature, {@code false} for a highlight or a line of the changelog
     */
    public boolean feature() {
        return this.tier == Tier.FEATURE;
    }

    /**
     * Returns the title.
     *
     * @return the title; always present for a highlight and a feature, empty for an entry declared without one
     */
    @NotNull
    public Optional<LocalizedText> title() {
        return Optional.ofNullable(this.title);
    }

    /**
     * Returns the text.
     *
     * @return the sentence that says what changed
     */
    @NotNull
    public LocalizedText text() {
        return this.text;
    }

    /**
     * Returns the illustration a highlight or a feature shows.
     *
     * @return the name of one of the owner's illustrations, or empty
     */
    @NotNull
    public Optional<String> illustration() {
        return Optional.ofNullable(this.illustration);
    }

    /**
     * Returns the screenshot a highlight or a feature shows.
     *
     * @return the name of one of the owner's screenshots, or empty
     */
    @NotNull
    public Optional<String> screenshot() {
        return Optional.ofNullable(this.screenshot);
    }

    /**
     * Returns the live demo a highlight or a feature plays.
     *
     * @return the demo's id in {@code shell/demo@1}, contributed by the owner's browser code, or empty
     */
    @NotNull
    public Optional<String> demo() {
        return Optional.ofNullable(this.demo);
    }

    /**
     * Returns the clip a highlight or a feature plays.
     *
     * @return the name of one of the owner's clips, or empty
     */
    @NotNull
    public Optional<String> clip() {
        return Optional.ofNullable(this.clip);
    }

    /**
     * Returns the frames a highlight or a feature shows.
     *
     * @return the name of one of the owner's frame sequences, or empty
     */
    @NotNull
    public Optional<String> frames() {
        return Optional.ofNullable(this.frames);
    }

    /**
     * Tells whether the picture of a highlight or a feature spans the width of the page.
     *
     * @return {@code true} if it was declared {@linkplain ReleaseEntrySpec#wide() wide}
     */
    public boolean wide() {
        return this.wide;
    }

    /**
     * Returns the area the change belongs to.
     *
     * @return the id of one of the owner's {@linkplain ReleaseNotes#areas() areas}, or empty
     */
    @NotNull
    public Optional<String> area() {
        return Optional.ofNullable(this.area);
    }

    /**
     * Returns whom the entry concerns.
     *
     * @return the audience
     */
    @NotNull
    public ReleaseAudience audience() {
        return this.audience;
    }

    /**
     * Returns where "Show me" leads.
     *
     * @return the target, or empty if the entry offers none
     */
    @NotNull
    public Optional<ReleaseTarget> opens() {
        return Optional.ofNullable(this.opens);
    }

    /**
     * Returns the addresses of the documentation of the change.
     *
     * @return absolute {@code https} addresses with a host, in declaration order, at most {@value #MAX_LINKS}; empty
     *         if the entry has none
     */
    @NotNull
    @Unmodifiable
    public List<URI> documentation() {
        return this.documentation;
    }

    /**
     * Describes the entry by kind and id.
     *
     * @return for example {@code ReleaseEntry[NEW paint-bucket, highlight]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ReleaseEntry[" + this.kind + " " + this.id + switch (this.tier) {
            case HIGHLIGHT -> ", highlight]";
            case FEATURE -> ", feature]";
            case ENTRY -> "]";
        };
    }

    /**
     * How the changelog tells an entry of a release.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Tier {

        /**
         * A highlight: a section of the release's story that also opens the page of news, at most
         * {@value ReleaseDefinition#MAX_HIGHLIGHTS} per release.
         */
        HIGHLIGHT,

        /**
         * A feature: a section of the release's story with its picture, which never opens the page of news, at most
         * {@value ReleaseDefinition#MAX_FEATURES} per release.
         */
        FEATURE,

        /**
         * An entry: one line of the changelog, in the grid of smaller changes when it has a title.
         */
        ENTRY
    }
}
