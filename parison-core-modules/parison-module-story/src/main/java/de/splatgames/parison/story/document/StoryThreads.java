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

package de.splatgames.parison.story.document;

import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.point.PointThread;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.api.story.StoryThread;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Keeps the threads of the story that story points still move.
 *
 * <p>A point names the threads it moves by their ids. The finder reports those names as references of
 * {@link StoryApi#THREAD_KIND}, so the project knows every point that uses a thread, also points the writer cannot see
 * and points in the trash. The guard of the story then refuses a change that removes a thread a point still uses: the
 * points the writer sees are counted from their content, the others from the project's count of uses, and only their
 * number is told, never which points they are. The guard of a point, in turn, refuses a change that starts moving a
 * thread the story no longer has.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StoryThreads {

    /**
     * Creates nothing; the class has only static members.
     */
    private StoryThreads() {
        throw new AssertionError("No instances");
    }

    /**
     * Finds the threads a story point moves.
     *
     * @param part       the part, always empty since points are stored whole
     * @param content    the point as stored
     * @param extensions the contributions, unused
     * @return one reference per named thread, at the path of its id
     */
    @NotNull
    @Unmodifiable
    static List<FoundReference> find(@NotNull final Optional<PartKey> part,
                                     @NotNull final JsonNode content,
                                     @NotNull final Extensions extensions) {
        final List<FoundReference> found = new ArrayList<>();
        final JsonNode threads = content.path("threads");
        for (int index = 0; index < threads.size(); index++) {
            final String id = threads.path(index).path("id").asString("");
            if (!id.isBlank()) {
                found.add(new FoundReference(StoryApi.THREAD_KIND.id(), id, null, "/threads/" + index + "/id"));
            }
        }
        return List.copyOf(found);
    }

    /**
     * Refuses a change of the story that removes a thread story points still move.
     *
     * @param edit the change
     * @return the refusal, or {@code null} if every removed thread is unused
     */
    @Nullable
    static String refusal(@NotNull final GuardedEdit<StoryContent> edit) {
        final Set<String> removed = new LinkedHashSet<>(ids(edit.before()));
        removed.removeAll(ids(edit.after()));
        if (removed.isEmpty()) {
            return null;
        }
        final List<ProjectDocument<PointContent>> seen = edit.documents().documents(StoryApi.POINT);
        for (final String thread : removed) {
            final String name = edit.before().threads().stream().filter(one -> one.id().equals(thread))
                    .map(StoryThread::name).map(String::strip).filter(found -> !found.isEmpty()).findFirst()
                    .map(found -> "The thread \"" + found + "\"").orElse("This thread");
            final int visible = (int) seen.stream().filter(point -> moves(point.content(), thread)).count();
            if (visible > 0) {
                return name + " is still moved by " + moments(visible) + ". Take it out of "
                        + (visible == 1 ? "that moment" : "those moments") + " first. Nothing was changed.";
            }
            final OptionalInt all = edit.documents().uses(StoryApi.THREAD_KIND, thread);
            if (all.isPresent() && all.getAsInt() > 0) {
                return name + " is still moved by " + moments(all.getAsInt()) + " you cannot see, in folders closed"
                        + " to you or in the trash, so it stays. Nothing was changed.";
            }
        }
        return null;
    }

    /**
     * Refuses a change of a story point that starts moving a thread the story does not have, as when the thread was
     * removed while the point was open.
     *
     * <p>Only threads the point did not move before count, so a point that still names a removed thread can be saved
     * as it is. A creation passes: an import brings points before or after their story. When the writer sees no story,
     * the change passes as well. Two saves at the same moment can still cross, the story's removal and the point's
     * new thread each judged before the other is stored; the window is that short.
     *
     * @param edit the change
     * @return the refusal, or {@code null} if every newly moved thread is one of the story's
     */
    @Nullable
    static String pointRefusal(@NotNull final GuardedEdit<PointContent> edit) {
        if (edit.creation()) {
            return null;
        }
        final Set<String> added = new LinkedHashSet<>(edit.after().threads().stream().map(PointThread::id).toList());
        edit.before().threads().stream().map(PointThread::id).forEach(added::remove);
        if (added.isEmpty()) {
            return null;
        }
        final List<ProjectDocument<StoryContent>> stories = edit.documents().documents(StoryApi.STORY);
        if (stories.isEmpty()) {
            return null;
        }
        final Set<String> known = new LinkedHashSet<>();
        stories.forEach(story -> known.addAll(ids(story.content())));
        return known.containsAll(added) ? null : "This moment names a thread the story no longer has; it was taken out"
                + " meanwhile. Pick the moment's threads again. Nothing was changed.";
    }

    /**
     * Returns the ids of the threads of a story.
     *
     * @param story the story
     * @return the ids, in the story's order
     */
    @NotNull
    @Unmodifiable
    private static List<String> ids(@NotNull final StoryContent story) {
        return story.threads().stream().map(StoryThread::id).toList();
    }

    /**
     * Tells whether a point moves a thread.
     *
     * @param point  the point
     * @param thread the thread's id
     * @return whether the point names it
     */
    private static boolean moves(@NotNull final PointContent point, @NotNull final String thread) {
        return point.threads().stream().map(PointThread::id).anyMatch(Objects.requireNonNull(thread)::equals);
    }

    /**
     * Counts moments in words.
     *
     * @param count the number, at least one
     * @return such as {@code 1 moment} or {@code 3 moments}
     */
    @NotNull
    private static String moments(final int count) {
        return count + (count == 1 ? " moment" : " moments");
    }
}
