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

package de.splatgames.parison.server.platform.releases.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The bodies of the release endpoints: the changelog of Parison and its modules, the news for one person in one
 * project, the person's switch for the page of news, and the administrators' view of what changed on the server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.releases.web.v1.ReleaseController
 */
public final class ReleaseViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private ReleaseViews() {
    }

    /**
     * The changelog of one owner: Parison itself or a module.
     *
     * @param owner    {@code shell} for Parison, otherwise the module id
     * @param name     the owner's name with its translations
     * @param version  the version the server runs, as declared
     * @param previous the version the server ran before the last change, or {@code null}
     * @param since    when the server first ran the current version, or {@code null} before it recorded it
     * @param releases the releases, newest first
     * @param areas    the areas of the owner's work its changes name, in the owner's order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleaseOwner", description = "The changelog of Parison (owner 'shell') or of one active module: "
            + "every release it declares, newest first, each with every entry, whomever it concerns.")
    public record Owner(
            @Schema(description = "'shell' for Parison itself, otherwise the module id.", example = "acme.tilemap")
            @NotNull String owner,
            @Schema(description = "The owner's name: 'Parison', or the module's display name.")
            @NotNull ModuleInfo.Localized name,
            @Schema(description = "The version the server runs, as the owner declares it.", example = "1.2.0")
            @NotNull String version,
            @Schema(description = "The version the server ran before the last change; null if it never changed.",
                    nullable = true, example = "1.1.0")
            @Nullable String previous,
            @Schema(description = "When this server first ran the current version, by its own clock; null before the "
                    + "server recorded it.", nullable = true)
            @Nullable Instant since,
            @ArraySchema(arraySchema = @Schema(description = "The releases, newest first."))
            @NotNull List<Release> releases,
            @ArraySchema(arraySchema = @Schema(description = "The areas of the owner's work, in its order, which the "
                    + "area of an entry names; group smaller changes by them."))
            @NotNull List<Area> areas) {
    }

    /**
     * One area of an owner's work.
     *
     * @param id   the area id
     * @param name the name with its translations
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleaseArea", description = "An area of an owner's work, such as Painting, by which the changelog "
            + "groups the changes of a release.")
    public record Area(
            @Schema(description = "The id, which entries name in area.", example = "painting") @NotNull String id,
            @Schema(description = "The name people read, at most 40 characters.")
            @NotNull ModuleInfo.Localized name) {
    }

    /**
     * One release.
     *
     * @param version    the version
     * @param date       the day it came out, or {@code null}
     * @param patch      whether it is a patch release
     * @param headline   what the release is about, or {@code null}
     * @param lead       one or two sentences under the headline, or {@code null}
     * @param highlights the highlights in the owner's order
     * @param entries    the features and entries in the owner's order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Release", description = "One release, told as a story: its headline and lead, its highlights, "
            + "which may open the page of news, its features, sections of the story with their pictures, and its "
            + "entries, the smaller changes.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Release(
            @Schema(description = "The version.", example = "1.2.0") @NotNull String version,
            @Schema(description = "The day the release came out; null if the owner declares none.", nullable = true)
            @Nullable LocalDate date,
            @Schema(description = "Whether the release is a patch release: its patch number is not zero. A patch "
                    + "release has no highlights and never opens the page of news.")
            boolean patch,
            @Schema(description = "What the release is about, at most 80 characters; absent if the owner declares "
                    + "none, then name the release by its owner and version.", nullable = true)
            @Nullable ModuleInfo.Localized headline,
            @Schema(description = "One or two sentences under the headline, at most 200 characters; absent if the "
                    + "owner declares none.", nullable = true)
            @Nullable ModuleInfo.Localized lead,
            @ArraySchema(arraySchema = @Schema(description = "At most three highlights; empty for a patch release."))
            @NotNull List<Entry> highlights,
            @ArraySchema(arraySchema = @Schema(description = "The features, at most six, and the entries, at most 24, "
                    + "in the owner's order; tier tells them apart."))
            @NotNull List<Entry> entries) {
    }

    /**
     * One highlight or entry of a release.
     *
     * @param id            the id, unique in the release
     * @param kind          NEW, IMPROVED, FIXED, CHANGED, SECURITY or ACTION_NEEDED
     * @param highlight     whether it is a highlight
     * @param tier          HIGHLIGHT, FEATURE or ENTRY
     * @param title         the title, or {@code null} for an entry without one
     * @param text          the sentence that says what changed
     * @param area          the id of the owner's area it belongs to, or {@code null}
     * @param wide          whether its picture spans the width of the page
     * @param illustration  the illustration of a highlight or feature, or {@code null}
     * @param screenshot    the screenshot of a highlight or feature, or {@code null}
     * @param clip          the clip of a highlight or feature, or {@code null}
     * @param frames        the frames of a highlight or feature, or {@code null}
     * @param demo          the id of the live demo a highlight or feature plays, or {@code null}
     * @param audience      whom it concerns, as declared
     * @param opens         where "Show me" leads, or {@code null}
     * @param documentation the documentation links, at most three
     * @param concernsYou   whether it concerns the person in the project asked about, or {@code null} when no project
     *                      was given
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleaseEntry", description = "One highlight, feature or entry of a release. Texts are plain "
            + "text written by the owner, never markup; show them as text. A text without a translation for the "
            + "person's language is shown in the owner's own language, and set the lang attribute to 'en' on it.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Entry(
            @Schema(description = "The id, unique in the release.", example = "place-many") @NotNull String id,
            @Schema(description = "The kind of change.", allowableValues = {"NEW", "IMPROVED", "FIXED", "CHANGED",
                    "SECURITY", "ACTION_NEEDED"}) @NotNull String kind,
            @Schema(description = "Whether it is a highlight, which has a title and may have pictures.")
            boolean highlight,
            @Schema(description = "How the changelog tells it: a highlight, which also opens the page of news; a "
                    + "feature, a section of the story with its picture; or an entry, in the grid of smaller changes "
                    + "with a title, else a line of the compact list.",
                    allowableValues = {"HIGHLIGHT", "FEATURE", "ENTRY"}) @NotNull String tier,
            @Schema(description = "The title, at most 80 characters; always present for a highlight and a feature, "
                    + "absent for an entry without one.", nullable = true) @Nullable ModuleInfo.Localized title,
            @Schema(description = "The sentence that says what changed, at most 200 characters.")
            @NotNull ModuleInfo.Localized text,
            @Schema(description = "The id of the owner's area the change belongs to; absent if it names none.",
                    example = "painting", nullable = true) @Nullable String area,
            @Schema(description = "Whether the picture of a highlight or feature spans the width of the page.")
            boolean wide,
            @Schema(description = "The illustration a highlight or feature shows; absent if it has none.",
                    nullable = true)
            @Nullable Picture illustration,
            @Schema(description = "The screenshot a highlight or feature shows where a variant fits the person's "
                    + "theme; absent if it has none or its files were refused. Show the illustration where it is "
                    + "absent.", nullable = true)
            @Nullable Shot screenshot,
            @Schema(description = "The silent clip a highlight or feature plays; absent if it has none or its files "
                    + "were refused. Show the frames, the screenshot or the illustration where it is absent.",
                    nullable = true)
            @Nullable Clip clip,
            @Schema(description = "The frames a highlight or feature shows, step by step; absent if it has none or a "
                    + "screenshot of them was refused.", nullable = true)
            @Nullable Frames frames,
            @Schema(description = "The id of the live demo a highlight plays: a contribution of the owner's browser "
                    + "code to the shell's slot shell/demo@1 (Parison's own for the owner shell), shown in place of "
                    + "the pictures wherever it can run. Absent if it has none; the illustration stays its fallback.",
                    example = "place-many", nullable = true)
            @Nullable String demo,
            @Schema(description = "Whom the entry concerns, as the owner declares it.")
            @NotNull Audience audience,
            @Schema(description = "Where 'Show me' leads; absent if the entry offers none.", nullable = true)
            @Nullable Target opens,
            @ArraySchema(arraySchema = @Schema(description = "The owner's documentation of the change, at most three "
                    + "plain links; empty if there is none. Open each in a new tab without a referrer, always show "
                    + "its host, and never fetch it for a preview."))
            @NotNull List<Link> documentation,
            @Schema(description = "Whether the entry concerns the person in the project the request named; absent "
                    + "when it named none.", nullable = true)
            @Nullable Boolean concernsYou) {
    }

    /**
     * An illustration of a highlight.
     *
     * @param name  the illustration name
     * @param url   the path of the checked illustration
     * @param scene whether it is a scene
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleasePicture", description = "An illustration of a highlight, still or a scene. Its url serves "
            + "the checked picture in the format of GET /api/v1/modules/{id}/illustrations/{name}.")
    public record Picture(
            @Schema(description = "The illustration name.", example = "place-objects") @NotNull String name,
            @Schema(description = "The path of the checked illustration.",
                    example = "/api/v1/modules/acme.tilemap/illustrations/place-objects") @NotNull String url,
            @Schema(description = "Whether it is a scene with steps.") boolean scene) {
    }

    /**
     * A screenshot of a highlight.
     *
     * @param name     the screenshot name
     * @param alt      what it shows, for people who cannot see it
     * @param width    the width of every variant in pixels
     * @param height   the height of every variant in pixels
     * @param variants the variants
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleaseScreenshot", description = "A screenshot of a highlight in its variants, always 16:10. Pick "
            + "the language first: the person's by the rule of LocalizedText, else the variants without a language, "
            + "the owner's own, usually English. Within it, take the variant of the person's theme, else the light "
            + "one. Show the highlight's illustration only where the screenshot is absent. Every variant has the "
            + "same size; reserve it before the picture loads. Use alt as the alternative text.")
    public record Shot(
            @Schema(description = "The screenshot name.", example = "place-many") @NotNull String name,
            @Schema(description = "What the picture shows, for people who cannot see it.")
            @NotNull ModuleInfo.Localized alt,
            @Schema(description = "The width of every variant in pixels.", example = "1280") int width,
            @Schema(description = "The height of every variant in pixels.", example = "800") int height,
            @ArraySchema(arraySchema = @Schema(description = "The variants: the owner's own language first, light "
                    + "then dark."))
            @NotNull List<Variant> variants) {
    }

    /**
     * A clip of a highlight or feature.
     *
     * @param name           the clip name
     * @param alt            what it shows, for people who cannot see it
     * @param transcript     what happens in it, step by step
     * @param width          the width of every variant in pixels
     * @param height         the height of every variant in pixels
     * @param durationMillis the duration of the first variant in milliseconds
     * @param variants       the variants
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleaseClip", description = "A short silent video of a highlight or feature in its variants, "
            + "always 16:10 and without sound. Pick the variant as for a screenshot. Show the poster until the clip "
            + "plays; play it muted and in a loop only while it is in view, never with reduced motion asked for or "
            + "on a slow connection unless the person presses play, always with a pause control. Name it by alt and "
            + "offer the transcript beside it.")
    public record Clip(
            @Schema(description = "The clip name.", example = "animate-tiles") @NotNull String name,
            @Schema(description = "What the clip shows, for people who cannot see it.")
            @NotNull ModuleInfo.Localized alt,
            @Schema(description = "What happens in the clip, step by step.")
            @NotNull ModuleInfo.Localized transcript,
            @Schema(description = "The width of every variant in pixels.", example = "1440") int width,
            @Schema(description = "The height of every variant in pixels.", example = "900") int height,
            @Schema(description = "The duration in milliseconds, at most 20000.", example = "9500")
            long durationMillis,
            @ArraySchema(arraySchema = @Schema(description = "The variants: the owner's own language first, light "
                    + "then dark."))
            @NotNull List<ClipVariant> variants) {
    }

    /**
     * One variant of a clip.
     *
     * @param language   the language tag, or {@code null} for the owner's own language
     * @param theme      {@code light} or {@code dark}
     * @param url        the path of the video file
     * @param mediaType  the media type of the video file
     * @param size       the size of the video file in bytes
     * @param durationMillis the duration of the video file in milliseconds
     * @param poster     the path of the poster
     * @param posterType the media type of the poster
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleaseClipVariant", description = "One video file of a clip and its poster.")
    public record ClipVariant(
            @Schema(description = "The BCP 47 tag of the variant's language; null for the owner's own language.",
                    nullable = true, example = "de") @Nullable String language,
            @Schema(description = "The theme the variant shows.", allowableValues = {"light", "dark"})
            @NotNull String theme,
            @Schema(description = "The path of the video file; it carries the file's content hash. The server "
                    + "answers byte ranges.", example = "/api/v1/releases/acme.tilemap/clips/animate-tiles.webm?v=3f2a")
            @NotNull String url,
            @Schema(description = "The media type of the video file.", allowableValues = {"video/webm", "video/mp4"})
            @NotNull String mediaType,
            @Schema(description = "The size of the video file in bytes, to name before playing on a slow "
                    + "connection.", example = "1835008") int size,
            @Schema(description = "The duration of this variant in milliseconds, at most 20000.", example = "9500")
            long durationMillis,
            @Schema(description = "The path of the poster, a still of the clip.",
                    example = "/api/v1/releases/acme.tilemap/clips/animate-tiles.poster.webp?v=9a1b")
            @NotNull String poster,
            @Schema(description = "The media type of the poster.", allowableValues = {"image/png", "image/webp"})
            @NotNull String posterType) {
    }

    /**
     * Frames of a highlight or feature.
     *
     * @param name   the name of the frames
     * @param frames the frames in order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleaseFrames", description = "Two to six screenshots with captions that walk through a gesture "
            + "step by step. Nothing moves on its own: the person moves from frame to frame.")
    public record Frames(
            @Schema(description = "The name of the frames.", example = "place-object") @NotNull String name,
            @ArraySchema(arraySchema = @Schema(description = "The frames in order."))
            @NotNull List<Frame> frames) {
    }

    /**
     * One frame of a sequence.
     *
     * @param caption    the step the frame shows
     * @param screenshot the screenshot, in its variants
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleaseFrame", description = "One frame: its caption and its screenshot.")
    public record Frame(
            @Schema(description = "The step the frame shows, at most 60 characters.")
            @NotNull ModuleInfo.Localized caption,
            @Schema(description = "The screenshot of the step.") @NotNull Shot screenshot) {
    }

    /**
     * One variant of a screenshot.
     *
     * @param language  the language tag, or {@code null} for the owner's own language
     * @param theme     {@code light} or {@code dark}
     * @param url       the path of the file
     * @param mediaType the media type of the file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleaseScreenshotVariant", description = "One file of a screenshot.")
    public record Variant(
            @Schema(description = "The BCP 47 tag of the variant's language; null for the owner's own language.",
                    nullable = true, example = "de") @Nullable String language,
            @Schema(description = "The theme the variant shows.", allowableValues = {"light", "dark"})
            @NotNull String theme,
            @Schema(description = "The path of the file; it carries the file's content hash, so it changes with the "
                    + "file.", example = "/api/v1/releases/acme.tilemap/screenshots/place-many.de.png?v=3f2a9c1e")
            @NotNull String url,
            @Schema(description = "The media type.", allowableValues = {"image/png", "image/webp"})
            @NotNull String mediaType) {
    }

    /**
     * Whom an entry concerns.
     *
     * @param activities     the activity ids
     * @param documentTypes  the document type names
     * @param administrators whether it concerns the server's administrators
     * @param everyone       whether it concerns everyone, viewers included
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleaseAudience", description = "Whom an entry concerns, as the owner declares it. An entry that "
            + "names nobody concerns everyone who does any of the owner's activities, or everyone in the project for "
            + "an owner without activities, but no viewer.")
    public record Audience(
            @ArraySchema(arraySchema = @Schema(description = "Ids of the owner's activities."))
            @NotNull List<String> activities,
            @ArraySchema(arraySchema = @Schema(description = "Names of the owner's document types."))
            @NotNull List<String> documentTypes,
            @Schema(description = "Whether the server's administrators are concerned.") boolean administrators,
            @Schema(description = "Whether everyone is concerned, viewers included.") boolean everyone) {
    }

    /**
     * Where "Show me" leads.
     *
     * @param kind {@code documentType}, {@code place} or {@code parisonPlace}
     * @param name the document type name in the module, the module's place name, or the name of Parison's place
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleaseTarget", description = "Where 'Show me' leads: the area of one of the module's document "
            + "types (documentType), a page the module's interface declares (place), or one of Parison's own places "
            + "(parisonPlace), named alike for every module and for Parison: project-start, project-modules, "
            + "project-members, project-languages, project-export, project-settings, how-i-work, account, "
            + "organizations, server-modules, server-people, server-sign-in, server-security-log, server-settings. "
            + "A server-* place is only on entries for administrators. Offer nothing where the person cannot open "
            + "the place.")
    public record Target(
            @Schema(description = "What the name names.", allowableValues = {"documentType", "place",
                    "parisonPlace"})
            @NotNull String kind,
            @Schema(description = "The name.", example = "map") @NotNull String name) {
    }

    /**
     * A documentation link.
     *
     * @param url  the https address
     * @param host the host, to show beside the link
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReleaseLink", description = "The owner's documentation of a change: an https address without "
            + "credentials, checked when the module loaded.")
    public record Link(
            @Schema(description = "The address.", example = "https://docs.example.com/tilemap/place-many")
            @NotNull String url,
            @Schema(description = "The host of the address, to show beside the link.", example = "docs.example.com")
            @NotNull String host) {
    }

    /**
     * What one person should hear about now, in one project.
     *
     * @param page       whether to open the page of news when the person lands on the project's start
     * @param showPage   the person's switch for the page of news
     * @param highlights the highlights for the page, at most five
     * @param more       how many further highlights concern the person
     * @param entries    the entries of the same releases that concern the person
     * @param owners     the owners with news, and the version to mark seen for each
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "News", description = "What changed since the person last heard, in Parison and in the modules "
            + "turned on in the project, filtered to what concerns their work there. Empty for anyone new: a person's "
            + "history starts when the server first reads it.")
    public record News(
            @Schema(description = "True when the page of news should open as the person lands on the project's "
                    + "start: there is a highlight for them and their switch is on. Never open it over open work.")
            boolean page,
            @Schema(description = "The person's switch: whether they want the page of news at all.")
            boolean showPage,
            @ArraySchema(arraySchema = @Schema(description = "The highlights for the page: Parison's first, then the "
                    + "modules', each owner's newest release first; at most five."))
            @NotNull List<NewsEntry> highlights,
            @Schema(description = "How many highlights that concern the person did not fit on the page.") int more,
            @ArraySchema(arraySchema = @Schema(description = "The entries of the same releases that concern the "
                    + "person, in the same order; the quiet line on the start page and the changelog show them."))
            @NotNull List<NewsEntry> entries,
            @ArraySchema(arraySchema = @Schema(description = "Every owner with news for the person. Once the page or "
                    + "the changelog was shown, send these to PUT /api/v1/me/releases/seen."))
            @NotNull List<NewsOwner> owners) {
    }

    /**
     * One highlight or entry in the news, with the release it belongs to.
     *
     * @param owner     the owner
     * @param ownerName the owner's name
     * @param version   the release version
     * @param entry     the highlight or entry
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NewsEntry", description = "A highlight or an entry of an unseen release that concerns the person.")
    public record NewsEntry(
            @Schema(description = "'shell' for Parison, otherwise the module id.", example = "acme.tilemap")
            @NotNull String owner,
            @Schema(description = "The owner's name.") @NotNull ModuleInfo.Localized ownerName,
            @Schema(description = "The version of the release.", example = "1.2.0") @NotNull String version,
            @Schema(description = "The highlight or entry.") @NotNull Entry entry) {
    }

    /**
     * An owner with news for the person.
     *
     * @param owner the owner
     * @param name  the owner's name
     * @param seen  the version the person had heard up to
     * @param upTo  the version to mark seen
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NewsOwner", description = "An owner with news for the person.")
    public record NewsOwner(
            @Schema(description = "'shell' for Parison, otherwise the module id.") @NotNull String owner,
            @Schema(description = "The owner's name.") @NotNull ModuleInfo.Localized name,
            @Schema(description = "The version the person had heard up to.", example = "1.0.0") @NotNull String seen,
            @Schema(description = "The version the server runs, without a snapshot marker; send this one to mark "
                    + "the news seen.",
                    example = "1.2.0") @NotNull String upTo) {
    }

    /**
     * The body that records which news a person has heard in a project.
     *
     * @param project    the project the news was heard in
     * @param owners     each owner with the version heard up to
     * @param highlights whether only the highlights the page of news showed were heard, not every entry
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "MarkSeen", description = "The news a person has heard in a project: for each owner, what concerns "
            + "them there up to a version. Each entry is recorded by itself, so news that concerns the person only "
            + "in another project still waits there.")
    public record MarkSeen(
            @Schema(description = "The project the news was heard in; the person must be able to reach it.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable UUID project,
            @ArraySchema(arraySchema = @Schema(description = "The owners, at most 100.",
                    requiredMode = Schema.RequiredMode.REQUIRED))
            @Nullable List<Seen> owners,
            @Schema(description = "True when only the page of news was shown: then only the highlights on its cards, "
                    + "at most five, count as heard, and the quiet entries keep waiting for the changelog. Absent or "
                    + "false: every entry that concerns the person in the project, as the changelog shows them.",
                    nullable = true) @Nullable Boolean highlights) {
    }

    /**
     * One owner heard up to a version.
     *
     * @param owner   the owner
     * @param version the version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SeenOwner", description = "One owner heard up to a version.")
    public record Seen(
            @Schema(description = "'shell' for Parison, otherwise the module id.", example = "acme.tilemap",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String owner,
            @Schema(description = "The version heard up to, at most the version the server runs.", example = "1.2.0",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String version) {
    }

    /**
     * The person's switch for the page of news.
     *
     * @param showPage whether the page of news opens when there is a highlight for the person
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "WhatsNewSetting", description = "Whether the page of news opens when the person enters a project "
            + "after an update with a highlight for them. Off, the quiet line on the start page stays. On by "
            + "default.")
    public record Setting(
            @Schema(description = "Whether the page of news opens.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Boolean showPage) {
    }

    /**
     * What changed on the server, for its administrators.
     *
     * @param startedAt when the current start recorded the versions, or {@code null}
     * @param changes   what changed at the current start
     * @param owners    every owner the server knows, with its state
     * @param actions   every entry needing action of the installed releases
     * @param security  every security entry of the installed releases
     * @param dataNotes the document types whose stored documents are upgraded to a newer data version when opened
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ServerModules", description = "What is installed on the server and what changed: the changes of "
            + "the last restart, every module with its state and versions, the entries that need action until an "
            + "administrator marks them done, and the documents that are upgraded to a newer data version when "
            + "opened.")
    public record ServerModules(
            @Schema(description = "When the current start recorded the versions.", nullable = true)
            @Nullable Instant startedAt,
            @ArraySchema(arraySchema = @Schema(description = "What changed at the last restart: Parison and the "
                    + "modules in their order, removed modules last."))
            @NotNull List<Change> changes,
            @ArraySchema(arraySchema = @Schema(description = "Parison first, then every module by id: active, "
                    + "failed, or removed."))
            @NotNull List<OwnerState> owners,
            @ArraySchema(arraySchema = @Schema(description = "Every ACTION_NEEDED entry of the installed releases, "
                    + "open ones first, newest release first."))
            @NotNull List<Action> actions,
            @ArraySchema(arraySchema = @Schema(description = "Every SECURITY entry of the installed releases, newest "
                    + "release first, whomever else it concerns; show them apart, even when nothing is to be done."))
            @NotNull List<NewsEntry> security,
            @ArraySchema(arraySchema = @Schema(description = "The document types with documents in an older data "
                    + "version, or whose data version rose at the last update."))
            @NotNull List<DataNote> dataNotes) {
    }

    /**
     * One change of the last restart.
     *
     * @param owner the owner
     * @param name  the owner's name
     * @param from  the version before, or {@code null}
     * @param to    the version now, or {@code null}
     * @param kind  INSTALLED, UPDATED, DOWNGRADED or REMOVED
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ServerModuleChange", description = "One change of the last restart.")
    public record Change(
            @Schema(description = "'shell' for Parison, otherwise the module id.") @NotNull String owner,
            @Schema(description = "The owner's name.") @NotNull ModuleInfo.Localized name,
            @Schema(description = "The version before; null for an owner run for the first time.", nullable = true)
            @Nullable String from,
            @Schema(description = "The version now; null for a removed owner.", nullable = true) @Nullable String to,
            @Schema(description = "What happened.", allowableValues = {"INSTALLED", "UPDATED", "DOWNGRADED",
                    "REMOVED"}) @NotNull String kind) {
    }

    /**
     * One owner with its state.
     *
     * @param owner        the owner
     * @param name         the owner's name
     * @param state        ACTIVE, FAILED or REMOVED
     * @param version      the version installed, or {@code null}
     * @param since        when the server first ran the recorded version, or {@code null}
     * @param previous     the version before the last change, or {@code null}
     * @param problems     why a failed module failed
     * @param warnings     what was left out of the owner's releases and pictures, and other warnings
     * @param untranslated which texts of the releases lack a translation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ServerModuleState", description = "Parison or one module, with its state and versions.")
    public record OwnerState(
            @Schema(description = "'shell' for Parison, otherwise the module id.") @NotNull String owner,
            @Schema(description = "The owner's name; for a removed module the name it last gave itself.")
            @NotNull ModuleInfo.Localized name,
            @Schema(description = "ACTIVE, FAILED, or REMOVED for a module the server ran before whose jar is gone.",
                    allowableValues = {"ACTIVE", "FAILED", "REMOVED"}) @NotNull String state,
            @Schema(description = "The version installed, or for a removed module the one it last ran; null if "
                    + "unknown.", nullable = true) @Nullable String version,
            @Schema(description = "When this server first ran the recorded version.", nullable = true)
            @Nullable Instant since,
            @Schema(description = "The version before the last change.", nullable = true) @Nullable String previous,
            @ArraySchema(arraySchema = @Schema(description = "Why a failed module failed."))
            @NotNull List<String> problems,
            @ArraySchema(arraySchema = @Schema(description = "Releases and screenshots left out, and other warnings."))
            @NotNull List<String> warnings,
            @ArraySchema(arraySchema = @Schema(description = "Texts of the releases without a translation into a "
                    + "language of the owner's name, each with the languages it lacks."))
            @NotNull List<Untranslated> untranslated) {
    }

    /**
     * A text of an owner's releases without a translation into some of the languages of the owner's name.
     *
     * @param text      the text: a highlight's title, an entry's text or a screenshot's alternative text
     * @param languages the language tags it lacks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "UntranslatedText", description = "A release text without a translation into some languages; "
            + "people in those languages read the owner's own text.")
    public record Untranslated(
            @Schema(description = "The text, in the owner's own language with the translations it has.")
            @NotNull ModuleInfo.Localized text,
            @ArraySchema(arraySchema = @Schema(description = "The language tags it lacks.", example = "[\"ja\"]"))
            @NotNull List<String> languages) {
    }

    /**
     * One entry needing action.
     *
     * @param owner     the owner
     * @param ownerName the owner's name
     * @param version   the release version
     * @param entry     the entry
     * @param done      who marked it done and when, or {@code null} while it is open
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ServerModuleAction", description = "An entry that needs action, open until an administrator marks "
            + "it done with PUT /api/v1/server/modules/actions/{owner}/{version}/{entry}.")
    public record Action(
            @Schema(description = "'shell' for Parison, otherwise the module id.") @NotNull String owner,
            @Schema(description = "The owner's name.") @NotNull ModuleInfo.Localized ownerName,
            @Schema(description = "The release version.", example = "1.2.0") @NotNull String version,
            @Schema(description = "The entry.") @NotNull Entry entry,
            @Schema(description = "Who marked it done and when; null while it is open.", nullable = true)
            @Nullable Done done) {
    }

    /**
     * Who marked an entry done and when.
     *
     * @param by the administrator, or {@code null} if their account was deleted
     * @param at when
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ServerModuleActionDone", description = "Who marked an entry done and when.")
    public record Done(
            @Schema(description = "The administrator; null if their account was deleted.", nullable = true)
            @Nullable AccountViews.UserReference by,
            @Schema(description = "When it was marked done.") @NotNull Instant at) {
    }

    /**
     * A document type whose documents are upgraded to a newer data version when opened.
     *
     * @param owner               the module id
     * @param ownerName           the module's name
     * @param documentType        the type name
     * @param documentTypeName    the type's display name, or {@code null}
     * @param previousDataVersion the data version before the last update, or {@code null}
     * @param dataVersion         the current data version
     * @param documentsToUpgrade  how many stored documents are in an older data version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ServerModuleDataNote", description = "A document type whose data version rose, or whose stored "
            + "documents are in an older data version. They are upgraded when opened and saved; after that, an older "
            + "version of the module cannot read them back.")
    public record DataNote(
            @Schema(description = "The module id.") @NotNull String owner,
            @Schema(description = "The module's name.") @NotNull ModuleInfo.Localized ownerName,
            @Schema(description = "The document type name within the module.", example = "table")
            @NotNull String documentType,
            @Schema(description = "The type's display name; null if the module declares none.", nullable = true)
            @Nullable ModuleInfo.Localized documentTypeName,
            @Schema(description = "The data version before the last update; null if it did not change.",
                    nullable = true) @Nullable Integer previousDataVersion,
            @Schema(description = "The current data version.") int dataVersion,
            @Schema(description = "How many stored documents, in every project, are in an older data version.")
            long documentsToUpgrade) {
    }
}
