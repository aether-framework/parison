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

package de.splatgames.parison.story.api;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.story.api.arc.ArcContent;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.story.StoryContent;
import java.util.Map;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * The id, the document types and the reference kinds of the Story module, for modules that read the story or point at
 * it.
 *
 * <h2>Usage</h2>
 * A module that reads the story declares the Story module as a dependency and names it by its id text in its
 * {@code define} ({@code ModuleId.of("core.story")}). A record that names a story point marks its reference with
 * {@link #POINT_KIND}, so the point shows where it is used and is not deleted while it is.
 *
 * <p>The module depends on Characters and World only. Modules that bring a point into the game point at it; the story
 * never depends on them.
 *
 * <p>The class only holds constants and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StoryContent
 * @see PointContent
 * @see ArcContent
 */
@ApiStatus.Experimental
public final class StoryApi {

    /**
     * The id of the Story module, {@code core.story}.
     *
     * <p>A module's {@code define} names the Story module as {@code ModuleId.of("core.story")} instead, because
     * reading this constant loads this class, which is missing when the Story module is not installed.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("core.story");

    /**
     * The story's head, {@code core.story:story}: one document per project, see {@link StoryContent}.
     */
    @NotNull
    public static final DocumentType<StoryContent> STORY = DocumentType.of(ID, "story", StoryContent.class);

    /**
     * Story points, {@code core.story:point}: one document per point, see {@link PointContent}.
     */
    @NotNull
    public static final DocumentType<PointContent> POINT = DocumentType.of(ID, "point", PointContent.class);

    /**
     * Arcs, {@code core.story:arc}: one document per character of the story, see {@link ArcContent}.
     */
    @NotNull
    public static final DocumentType<ArcContent> ARC = DocumentType.of(ID, "arc", ArcContent.class);

    /**
     * References to a story point, {@code core.story/point}; the target id is the point document's id.
     */
    @NotNull
    public static final ReferenceKind POINT_KIND = ReferenceKind.of(ID, "point",
            LocalizedText.of("Story point", Map.of("de", "Storypunkt", "ja", "ストーリーポイント"))).targets(POINT);

    /**
     * References to an arc, {@code core.story/arc}; the target id is the arc document's id.
     */
    @NotNull
    public static final ReferenceKind ARC_KIND = ReferenceKind.of(ID, "arc",
            LocalizedText.of("Character arc", Map.of("de", "Figurenbogen", "ja", "キャラクターアーク"))).targets(ARC);

    /**
     * References from a story point to a thread of the story, {@code core.story/thread}; the target id is the thread's
     * id, which is unique in the project since the story exists once per project.
     */
    @NotNull
    public static final ReferenceKind THREAD_KIND = ReferenceKind.of(ID, "thread",
            LocalizedText.of("Story thread", Map.of("de", "Handlungsstrang", "ja", "物語の筋")));

    /**
     * The story as a person may see it, {@code core.story/story@1}; see {@link StoryService}.
     */
    @NotNull
    public static final ServiceRef<StoryService> STORY_SERVICE = ServiceRef.of(ID, "story", 1, StoryService.class);

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private StoryApi() {
    }
}
