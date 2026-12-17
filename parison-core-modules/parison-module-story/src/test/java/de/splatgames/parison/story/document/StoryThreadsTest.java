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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.story.StoryModule;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.point.PointThread;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.api.story.StoryThread;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests that the story keeps the threads its points still move, the points the writer cannot see included.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("StoryThreads")
final class StoryThreadsTest {

    /**
     * The module as declared.
     */
    private static final ModuleDefinition DEFINITION = ModuleTester.of(StoryModule.class).definition();

    /**
     * Creates the test.
     */
    StoryThreadsTest() {
    }

    /**
     * Tests that a point reports every thread it moves at the path of the thread's id.
     */
    @Test
    @DisplayName("finds the threads a point moves")
    void findsThreads() {
        final JsonNode stored = definition(StoryApi.POINT).codec()
                .encodeStart(JsonNodeOps.INSTANCE, point("main", "side")).result().orElseThrow();

        final List<FoundReference> found = definition(StoryApi.POINT).referenceFinder().orElseThrow()
                .find(Optional.empty(), stored, Extensions.none());

        assertThat(found).containsExactly(
                new FoundReference(StoryApi.THREAD_KIND.id(), "main", null, "/threads/0/id"),
                new FoundReference(StoryApi.THREAD_KIND.id(), "side", null, "/threads/1/id"));
        assertThat(DEFINITION.referenceKinds()).contains(StoryApi.THREAD_KIND);
    }

    /**
     * Tests that removing a thread a visible point moves is refused with the number of points.
     */
    @Test
    @DisplayName("refuses removing a thread a visible moment moves")
    void refusesVisibleUses() {
        final String refusal = refusal(ProjectDocuments.of(List.of(moment("p1", "main"), moment("p2", "main"),
                moment("p3", "side")), (kind, target) -> 2));

        assertThat(refusal).contains("\"Main\"").contains("2 moments").contains("Nothing was changed")
                .doesNotContain("cannot see");
    }

    /**
     * Tests that removing a thread only hidden or trashed points move is refused with their number and nothing else.
     */
    @Test
    @DisplayName("refuses removing a thread moments the writer cannot see move")
    void refusesHiddenUses() {
        final String refusal = refusal(ProjectDocuments.of(List.of(moment("p3", "side")), (kind, target) ->
                kind.equals(StoryApi.THREAD_KIND) && target.equals("main") ? 1 : 0));

        assertThat(refusal).contains("1 moment you cannot see").contains("Nothing was changed")
                .doesNotContain("p1").doesNotContain("p3");
    }

    /**
     * Tests that an unused thread goes, also when the project cannot count uses.
     */
    @Test
    @DisplayName("lets an unused thread go")
    void letsUnusedThreadsGo() {
        assertThat(refusal(ProjectDocuments.of(List.of(moment("p3", "side")), (kind, target) -> 0))).isNull();
        assertThat(refusal(ProjectDocuments.of(List.of(moment("p3", "side"))))).isNull();
    }

    /**
     * Tests that a change keeping every thread is never refused, however many points use them.
     */
    @Test
    @DisplayName("lets a change go that keeps every thread")
    void keepsThreads() {
        final StoryContent story = story(thread("main", "Main"));
        final String refusal = guard(story, story(thread("main", "Renamed")),
                ProjectDocuments.of(List.of(moment("p1", "main")), (kind, target) -> 5));

        assertThat(refusal).isNull();
    }

    /**
     * Tests that a point may not start moving a thread the story it sees does not have, so a thread removed meanwhile
     * is not named again; what it moved before stays, and so does what it is created with.
     */
    @Test
    @DisplayName("refuses a moment moving a thread the story no longer has")
    void refusesUnknownThreads() {
        final ProjectDocuments story = ProjectDocuments.of(List.of(new ProjectDocument<>(StoryApi.STORY, "story",
                "Story", story(thread("main", "Main")))));

        assertThat(pointGuard(point(), point("gone"), story, false)).contains("no longer has")
                .contains("Nothing was changed");
        assertThat(pointGuard(point("main"), point("main", "gone"), story, false)).isNotNull();
        assertThat(pointGuard(point(), point("main"), story, false)).isNull();
        assertThat(pointGuard(point("gone"), point("gone", "main"), story, false)).isNull();
        assertThat(pointGuard(point("main", "gone"), point("main"), story, false)).isNull();
        assertThat(pointGuard(PointContent.EMPTY, point("gone"), story, true)).isNull();
        assertThat(pointGuard(point(), point("gone"), ProjectDocuments.none(), false)).isNull();
    }

    /**
     * Asks the point's guard about a change.
     *
     * @param before    the point before
     * @param after     the point after
     * @param documents what the writer sees
     * @param creation  whether the change creates the point
     * @return the refusal, or {@code null}
     */
    @Nullable
    private static String pointGuard(@NotNull final PointContent before, @NotNull final PointContent after,
                                     @NotNull final ProjectDocuments documents, final boolean creation) {
        return definition(StoryApi.POINT).guard().orElseThrow().refusal(new GuardedEdit<>(DocumentRef.of("p1"),
                before, after, EditSource.direct(), documents, creation));
    }

    /**
     * Asks the guard about removing the thread {@code main} and keeping {@code side}.
     *
     * @param documents what the writer sees and how many use a thread
     * @return the refusal, or {@code null}
     */
    @Nullable
    private static String refusal(@NotNull final ProjectDocuments documents) {
        return guard(story(thread("main", "Main"), thread("side", "Side")), story(thread("side", "Side")),
                documents);
    }

    /**
     * Asks the story's guard about a change.
     *
     * @param before    the story before
     * @param after     the story after
     * @param documents what the writer sees
     * @return the refusal, or {@code null}
     */
    @Nullable
    private static String guard(@NotNull final StoryContent before, @NotNull final StoryContent after,
                                @NotNull final ProjectDocuments documents) {
        return definition(StoryApi.STORY).guard().orElseThrow().refusal(new GuardedEdit<>(DocumentRef.of("story"),
                before, after, EditSource.direct(), documents));
    }

    /**
     * Returns the declaration of a document type of the module.
     *
     * @param type the type
     * @param <T>  its content
     * @return its declaration
     */
    @SuppressWarnings("unchecked")
    @NotNull
    private static <T> DocumentDefinition<T> definition(@NotNull final DocumentType<T> type) {
        return (DocumentDefinition<T>) DEFINITION.documents().stream()
                .filter(declared -> declared.type().equals(type)).findFirst().orElseThrow();
    }

    /**
     * Returns a story with threads.
     *
     * @param threads the threads
     * @return the story
     */
    @NotNull
    private static StoryContent story(@NotNull final StoryThread... threads) {
        final StoryContent empty = StoryContent.EMPTY;
        return new StoryContent(empty.logline(), empty.setting(), empty.ending(), empty.shape(), List.of(threads),
                empty.slots(), empty.answers(), KeptFields.NONE);
    }

    /**
     * Returns a thread.
     *
     * @param id   its id
     * @param name its name
     * @return the thread
     */
    @NotNull
    private static StoryThread thread(@NotNull final String id, @NotNull final String name) {
        return new StoryThread(id, name, "", "", KeptFields.NONE);
    }

    /**
     * Returns a visible point.
     *
     * @param id      its document id
     * @param threads the threads it moves
     * @return the point
     */
    @NotNull
    private static ProjectDocument<?> moment(@NotNull final String id, @NotNull final String... threads) {
        return new ProjectDocument<>(StoryApi.POINT, id, id, point(threads));
    }

    /**
     * Returns a point's content.
     *
     * @param threads the threads it moves
     * @return the content
     */
    @NotNull
    private static PointContent point(@NotNull final String... threads) {
        final PointContent empty = PointContent.EMPTY;
        return new PointContent("A moment", empty.summary(), empty.slotId(), empty.rank(),
                Arrays.stream(threads).map(id -> new PointThread(id, KeptFields.NONE)).toList(),
                empty.people(), empty.flags(), empty.state(), empty.notes(), empty.serves(), KeptFields.NONE);
    }
}
