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

package de.splatgames.parison.story;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.story.agent.StoryAgent;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.cast.CastActions;
import de.splatgames.parison.story.document.StoryDocuments;
import de.splatgames.parison.story.format.StoryExport;
import de.splatgames.parison.story.point.PointActions;
import de.splatgames.parison.story.reading.ProjectStory;
import de.splatgames.parison.story.reading.StoryChecks;
import org.jetbrains.annotations.NotNull;

/**
 * The Story module: what a game's story is about, its points, its threads and the arcs of its characters.
 *
 * <p>Every text is the author's; the module asks, orders and counts, and never writes a story itself. Instances are
 * stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StoryModule implements ParisonModule {

    /**
     * The module's id, {@code core.story}.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("core.story");

    /**
     * Creates the module; the platform creates it through the manifest's main class.
     */
    public StoryModule() {
        // Nothing to set up: the declaration happens in define.
    }

    /**
     * Declares the module, its story, point and arc documents, how others read them, what it points out, and the
     * modules it builds on: Characters for the people of the story and the World for the flags its points set and
     * need.
     *
     * @param module the declaration
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.legal().license("Apache-2.0").copyright("2026 Splatgames.de Software and Contributors");
        module.id(ID)
                .version("0.1.0")
                .requiresHost("^0.1")
                .displayName("Story")
                .displayName("de", "Story")
                .displayName("ja", "ストーリー")
                .description("The story of a game: what it is about, what happens and who changes")
                .description("de", "Die Story eines Spiels: worum es geht, was passiert und wer sich verändert")
                .description("ja", "ゲームの物語：テーマ、出来事、変わっていく人物")
                .icon("book-open");
        StoryDocuments.define(module);
        module.service(StoryApi.STORY_SERVICE, "1.0", ProjectStory::open)
                .check(new StoryChecks(), StoryApi.STORY, StoryApi.POINT);
        StoryAgent.declare(module);
        PointActions.declare(module);
        CastActions.declare(module);
        StoryExport.declare(module);
        StoryReleases.declare(module);
        final ModuleId characters = ModuleId.of("core.npc");
        module.dependsOn(characters, "^0.1")
                .dependencyReason(characters, "for the people of the story")
                .dependencyReason(characters, "de", "für die Figuren der Story")
                .dependencyReason(characters, "ja", "物語の登場人物のため");
        final ModuleId world = ModuleId.of("core.world");
        module.dependsOn(world, "^0.1")
                .dependencyReason(world, "for the flags a story point sets or needs")
                .dependencyReason(world, "de", "für die Flags, die ein Storypunkt setzt oder braucht")
                .dependencyReason(world, "ja", "ストーリーポイントが立てる、または必要とするフラグのため");
    }

    /**
     * Names the module.
     *
     * @return {@code StoryModule[core.story]}
     */
    @NotNull
    @Override
    public String toString() {
        return "StoryModule[" + ID.value() + "]";
    }
}
