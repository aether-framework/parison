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

import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.story.api.reading.Finding;
import de.splatgames.parison.story.api.reading.PointReading;
import de.splatgames.parison.story.api.reading.Reading;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The story of the project the caller works in, as the caller's person may see it.
 *
 * <p>Another module asks for it with {@link StoryApi#STORY_SERVICE} where it runs. A conversation editor that shows
 * which story points a conversation belongs to reads:
 * {@snippet lang=java :
 * final List<PointReading> points = context.services().find(StoryApi.STORY_SERVICE)
 *         .map(story -> story.servedBy(DocumentRef.of(conversation.id())))
 *         .orElse(List.of());
 * }
 *
 * <h2>Rights</h2>
 * A document the person may not read is not in the answer, in no list, count or name. The names of characters and the
 * keys of flags come from their own modules, which answer for the same person; what the person may not see there
 * reads like something deleted.
 *
 * <h2>One state</h2>
 * The documents are read once, when the first method is called; every method of one service answers from them.
 *
 * <p>The service only reads. Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Reading
 */
@ApiStatus.Experimental
@ApiStatus.NonExtendable
public interface StoryService {

    /**
     * Returns the whole story with every name resolved.
     *
     * @return the reading; an empty one if the project has no story yet
     */
    @NotNull
    Reading reading();

    /**
     * Returns the points in story order.
     *
     * @return the points
     */
    @NotNull
    @Unmodifiable
    default List<PointReading> points() {
        return this.reading().points();
    }

    /**
     * Finds a point.
     *
     * @param point the point's document
     * @return the point, or empty if there is none the person may see
     * @throws NullPointerException if {@code point} is {@code null}
     */
    @NotNull
    default Optional<PointReading> point(@NotNull final DocumentRef point) {
        return this.reading().point(point);
    }

    /**
     * Finds the points a document of the game brings into the game.
     *
     * @param target the document, such as a conversation or a cutscene
     * @return the points that name it, in story order; empty if none does
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @NotNull
    @Unmodifiable
    default List<PointReading> servedBy(@NotNull final DocumentRef target) {
        return this.reading().servedBy(target);
    }

    /**
     * Returns what the author may want to look at. Open questions are not among it.
     *
     * @return the findings
     */
    @NotNull
    @Unmodifiable
    default List<Finding> findings() {
        return this.reading().findings();
    }
}
