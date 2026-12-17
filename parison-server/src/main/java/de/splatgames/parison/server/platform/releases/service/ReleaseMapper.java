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
import de.splatgames.parison.module.api.media.Clip;
import de.splatgames.parison.module.api.media.ClipDefinition;
import de.splatgames.parison.module.api.media.FramesDefinition;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.media.ScreenshotDefinition;
import de.splatgames.parison.module.api.release.ReleaseAudience;
import de.splatgames.parison.module.api.release.ReleaseDefinition;
import de.splatgames.parison.module.api.release.ReleaseEntry;
import de.splatgames.parison.module.api.release.ReleaseTarget;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import de.splatgames.parison.server.platform.modules.service.ModuleMapper;
import de.splatgames.parison.server.platform.releases.dto.ReleaseViews;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Turns checked releases into the bodies the release endpoints answer with.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseViews
 */
public final class ReleaseMapper {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ReleaseMapper() {
    }

    /**
     * Describes one release.
     *
     * @param owner    the owner
     * @param release  the release
     * @param concerns tells whether an entry concerns the person asked about, or {@code null} when nobody was named
     * @return the body
     */
    @NotNull
    public static ReleaseViews.Release release(@NotNull final ReleaseOwner owner,
                                               @NotNull final ReleaseDefinition release,
                                               @Nullable final Predicate<ReleaseEntry> concerns) {
        return new ReleaseViews.Release(release.version().toString(), release.date().orElse(null), release.patch(),
                release.headline().map(ReleaseMapper::localized).orElse(null),
                release.lead().map(ReleaseMapper::localized).orElse(null),
                release.highlights().stream().map(entry -> entry(owner, entry, concerns)).toList(),
                release.entries().stream().map(entry -> entry(owner, entry, concerns)).toList());
    }

    /**
     * Describes one highlight, feature or entry.
     *
     * @param owner    the owner
     * @param entry    the highlight or entry
     * @param concerns tells whether the entry concerns the person asked about, or {@code null} when nobody was named
     * @return the body
     */
    @NotNull
    public static ReleaseViews.Entry entry(@NotNull final ReleaseOwner owner,
                                           @NotNull final ReleaseEntry entry,
                                           @Nullable final Predicate<ReleaseEntry> concerns) {
        final ReleaseAudience audience = entry.audience();
        return new ReleaseViews.Entry(entry.id(), entry.kind().name(), entry.highlight(), entry.tier().name(),
                entry.title().map(ReleaseMapper::localized).orElse(null), localized(entry.text()),
                entry.area().orElse(null), entry.wide(),
                entry.illustration().map(name -> picture(owner, name)).orElse(null),
                entry.screenshot().map(name -> shot(owner, name)).orElse(null),
                entry.clip().map(name -> clip(owner, name)).orElse(null),
                entry.frames().map(name -> frames(owner, name)).orElse(null),
                entry.demo().orElse(null),
                new ReleaseViews.Audience(audience.activities(), audience.documentTypes(), audience.administrators(),
                        audience.everyone()),
                entry.opens().map(ReleaseMapper::target).orElse(null),
                entry.documentation().stream().map(uri -> new ReleaseViews.Link(uri.toString(), uri.getHost()))
                        .toList(),
                concerns == null ? null : concerns.test(entry));
    }

    /**
     * Converts a text.
     *
     * @param text the text
     * @return the body
     */
    @NotNull
    public static ModuleInfo.Localized localized(@NotNull final LocalizedText text) {
        return new ModuleInfo.Localized(text.text(), text.translations());
    }

    /**
     * Returns the address of one of an owner's illustrations.
     *
     * @param owner the owner
     * @param name  the illustration name
     * @return {@code /api/v1/releases/shell/illustrations/<name>} for Parison, the module's illustration address
     *         otherwise
     */
    @NotNull
    public static String illustrationUrl(@NotNull final ReleaseOwner owner, @NotNull final String name) {
        return owner.shell() ? "/api/v1/releases/" + ReleaseOwner.SHELL + "/illustrations/" + name
                : ModuleMapper.illustrationUrl(owner.id(), name);
    }

    /**
     * Describes an illustration of a highlight.
     *
     * @param owner the owner
     * @param name  the illustration name
     * @return the body, or {@code null} if the owner's file of it was refused
     */
    @Nullable
    private static ReleaseViews.Picture picture(@NotNull final ReleaseOwner owner, @NotNull final String name) {
        final Illustration illustration = owner.illustrations().get(name);
        return illustration == null ? null : new ReleaseViews.Picture(name, illustrationUrl(owner, name),
                illustration.definition().scene());
    }

    /**
     * Describes a screenshot of a highlight.
     *
     * @param owner the owner
     * @param name  the screenshot name
     * @return the body, or {@code null} if the owner's files of it were refused
     */
    @Nullable
    private static ReleaseViews.Shot shot(@NotNull final ReleaseOwner owner, @NotNull final String name) {
        final List<Screenshot> variants = owner.screenshots().get(name);
        if (variants == null || variants.isEmpty()) {
            return null;
        }
        final ScreenshotDefinition definition = variants.getFirst().definition();
        return new ReleaseViews.Shot(name, localized(definition.alt()), variants.getFirst().width(),
                variants.getFirst().height(), variants.stream().map(variant -> new ReleaseViews.Variant(
                        variant.variant().language(), variant.variant().dark() ? "dark" : "light", owner.url(variant),
                        variant.format().mediaType())).toList());
    }

    /**
     * Describes a clip of a highlight or feature.
     *
     * @param owner the owner
     * @param name  the clip name
     * @return the body, or {@code null} if the owner's files of it were refused
     */
    @Nullable
    private static ReleaseViews.Clip clip(@NotNull final ReleaseOwner owner, @NotNull final String name) {
        final List<Clip> variants = owner.clips().get(name);
        if (variants == null || variants.isEmpty()) {
            return null;
        }
        final Clip first = variants.getFirst();
        final ClipDefinition definition = first.definition();
        return new ReleaseViews.Clip(name, localized(definition.alt()), localized(definition.transcript()),
                first.width(), first.height(), first.durationMillis(), variants.stream().map(variant ->
                        new ReleaseViews.ClipVariant(variant.variant().language(), variant.variant().dark() ? "dark"
                                : "light", owner.url(variant, false), variant.format().mediaType(), variant.size(),
                                variant.durationMillis(), owner.url(variant, true),
                                variant.posterFormat().mediaType())).toList());
    }

    /**
     * Describes frames of a highlight or feature.
     *
     * @param owner the owner
     * @param name  the name of the frames
     * @return the body, or {@code null} if the frames or the files of one of their screenshots were refused
     */
    @Nullable
    private static ReleaseViews.Frames frames(@NotNull final ReleaseOwner owner, @NotNull final String name) {
        final FramesDefinition definition = owner.notes().frames(name).orElse(null);
        if (definition == null) {
            return null;
        }
        final List<ReleaseViews.Frame> frames = new ArrayList<>();
        for (final FramesDefinition.Frame frame : definition.frames()) {
            final ReleaseViews.Shot shot = shot(owner, frame.screenshot());
            if (shot == null) {
                return null;
            }
            frames.add(new ReleaseViews.Frame(localized(frame.caption()), shot));
        }
        return new ReleaseViews.Frames(name, frames);
    }

    /**
     * Describes the areas of an owner.
     *
     * @param owner the owner
     * @return the areas in the owner's order
     */
    @NotNull
    public static List<ReleaseViews.Area> areas(@NotNull final ReleaseOwner owner) {
        return owner.notes().areas().stream().map(area -> new ReleaseViews.Area(area.id(), localized(area.name())))
                .toList();
    }

    /**
     * Describes a "Show me" target.
     *
     * @param target the target
     * @return the body
     */
    @NotNull
    private static ReleaseViews.Target target(@NotNull final ReleaseTarget target) {
        final String kind = switch (target.kind()) {
            case DOCUMENT_TYPE -> "documentType";
            case PLACE -> "place";
            case PARISON_PLACE -> "parisonPlace";
        };
        return new ReleaseViews.Target(kind, target.name());
    }
}
