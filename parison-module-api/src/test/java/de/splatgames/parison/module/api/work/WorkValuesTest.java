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

package de.splatgames.parison.module.api.work;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the values of open work: {@link WorkScope}, {@link WorkCount} and {@link WorkQueue}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class WorkValuesTest {

    @Test
    @DisplayName("a scope is a language tag or a plain name with the rules of a progress facet id")
    void scopes() {
        assertThat(WorkScope.language("pt-BR")).isEqualTo(new WorkScope(ProgressFacet.Kind.LANGUAGE, "pt-BR"));
        assertThat(WorkScope.of("Cave")).isEqualTo(new WorkScope(ProgressFacet.Kind.PLAIN, "Cave"));
        assertThat(WorkScope.of(ProgressFacet.language("ja", 1, 2))).isEqualTo(WorkScope.language("ja"));
        assertThat(WorkScope.of(ProgressFacet.of("Cave", 1, 2))).isEqualTo(WorkScope.of("Cave"));
        assertThat(WorkScope.of("a".repeat(64)).id()).hasSize(64);
        assertThat(WorkScope.of("洞窟 🦇").id()).isEqualTo("洞窟 🦇");

        assertThatThrownBy(() -> WorkScope.language("not a tag")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The language work scope \"not a tag\" is not a well-formed BCP 47 language tag; use a "
                        + "tag such as en, ja or pt-BR, or WorkScope.of(...) for a part that is not a language");
        assertThatThrownBy(() -> WorkScope.of(" ")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A work scope id must not be blank");
        assertThatThrownBy(() -> WorkScope.of("a".repeat(65))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The work scope id \"" + "a".repeat(64) + "...\" has 65 characters; the maximum is 64");
        assertThatThrownBy(() -> WorkScope.of("Cave\r\nLake")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The work scope id \"Cave\r\nLake\" contains a control character such as a line break; "
                        + "use a short single-line name");
        assertThatThrownBy(() -> new WorkScope(null, "a")).isInstanceOf(NullPointerException.class)
                .hasMessage("kind");
        assertThatThrownBy(() -> WorkScope.of((String) null)).isInstanceOf(NullPointerException.class)
                .hasMessage("id");
        assertThatThrownBy(() -> WorkScope.of((ProgressFacet) null)).isInstanceOf(NullPointerException.class)
                .hasMessage("facet");
    }

    @Test
    @DisplayName("a count names its queue, an optional scope, and is never negative")
    void counts() {
        assertThat(WorkCount.of("holes", 0)).isEqualTo(new WorkCount("holes", Optional.empty(), 0));
        assertThat(WorkCount.of("holes", WorkScope.of("Cave"), Integer.MAX_VALUE).scope())
                .contains(WorkScope.of("Cave"));

        assertThatThrownBy(() -> WorkCount.of("holes", -1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The work count of queue holes is negative (-1); count from 0");
        assertThatThrownBy(() -> WorkCount.of(null, 1)).isInstanceOf(NullPointerException.class).hasMessage("queue");
        assertThatThrownBy(() -> WorkCount.of("holes", null, 1)).isInstanceOf(NullPointerException.class)
                .hasMessage("scope");
        assertThatThrownBy(() -> new WorkCount("holes", null, 1)).isInstanceOf(NullPointerException.class)
                .hasMessage("scope");
    }

    @Test
    @DisplayName("a queue gains translations and activities through copies")
    void queues() {
        final WorkQueue spawns = WorkQueue.of("unplaced-spawns", ProgressState.PROBLEM, "Unplaced spawn points");

        final WorkQueue named = spawns.named("de", "Spawnpunkte").named("ja", "スポーン地点").named("DE", "Spawns");
        final WorkQueue served = named.forActivities("place-objects", "paint-maps").forActivities("place-objects");

        assertThat(spawns.name()).isEqualTo(LocalizedText.of("Unplaced spawn points"));
        assertThat(spawns.activities()).isEmpty();
        assertThat(named.name().translations()).isEqualTo(Map.of("DE", "Spawns", "ja", "スポーン地点"));
        assertThat(named.name().in("de-AT")).isEqualTo("Spawns");
        assertThat(served.activities()).containsExactly("place-objects");
        assertThat(named.forActivities("b", "a", "b").activities()).containsExactly("b", "a");
        assertThat(served).isEqualTo(new WorkQueue("unplaced-spawns", named.name(), ProgressState.PROBLEM,
                Set.of("place-objects")));
        assertThatThrownBy(() -> served.activities().add("x")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("a queue is seen by everybody until it is made exclusive, which later copies keep")
    void exclusiveQueues() {
        final WorkQueue notes = WorkQueue.of("without-note", ProgressState.MISSING, "Notes to write");

        final WorkQueue exclusive = notes.forActivities("write-source").exclusiveToActivities();
        final WorkQueue renamed = exclusive.named("de", "Notizen zu schreiben").forActivities("write-source", "lead");

        assertThat(notes.exclusive()).isFalse();
        assertThat(new WorkQueue("x", LocalizedText.of("X"), ProgressState.MISSING, Set.of()).exclusive()).isFalse();
        assertThat(exclusive.exclusive()).isTrue();
        assertThat(exclusive.activities()).containsExactly("write-source");
        assertThat(renamed.exclusive()).isTrue();
        assertThat(renamed.activities()).containsExactly("write-source", "lead");
        assertThat(exclusive).isNotEqualTo(notes.forActivities("write-source"));
    }

    @Test
    @DisplayName("a queue copies its activities and rejects null and invalid texts")
    void queueRejectsBadInput() {
        final Set<String> activities = new HashSet<>(Set.of("paint"));
        final WorkQueue queue = new WorkQueue("holes", LocalizedText.of("Holes"), ProgressState.MISSING, activities);
        activities.add("later");

        assertThat(queue.activities()).containsExactly("paint");
        assertThatThrownBy(() -> WorkQueue.of("holes", ProgressState.MISSING, " "))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("The text is blank");
        assertThatThrownBy(() -> queue.named("not a tag", "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> queue.named(null, "x")).isInstanceOf(NullPointerException.class)
                .hasMessage("languageTag");
        assertThatThrownBy(() -> queue.named("de", null)).isInstanceOf(NullPointerException.class)
                .hasMessage("translation");
        assertThatThrownBy(() -> queue.forActivities((String[]) null)).isInstanceOf(NullPointerException.class)
                .hasMessage("activityIds");
        assertThatThrownBy(() -> queue.forActivities("a", null)).isInstanceOf(NullPointerException.class)
                .hasMessage("activity");
        assertThatThrownBy(() -> WorkQueue.of(null, ProgressState.MISSING, "x")).isInstanceOf(
                NullPointerException.class).hasMessage("id");
        assertThatThrownBy(() -> WorkQueue.of("x", null, "x")).isInstanceOf(NullPointerException.class)
                .hasMessage("state");
        assertThatThrownBy(() -> WorkQueue.of("x", ProgressState.MISSING, null)).isInstanceOf(
                NullPointerException.class).hasMessage("name");
    }

    @Test
    @DisplayName("the default queues are one per open state with generic words in English, German and Japanese")
    void defaults() {
        assertThat(WorkQueue.defaults()).extracting(WorkQueue::id, WorkQueue::state).containsExactly(
                tuple("missing", ProgressState.MISSING),
                tuple("in-progress", ProgressState.IN_PROGRESS),
                tuple("attention", ProgressState.ATTENTION),
                tuple("problem", ProgressState.PROBLEM));
        assertThat(WorkQueue.defaults()).extracting(queue -> queue.name().text())
                .containsExactly("Missing", "In progress", "Needs attention", "Problems");
        assertThat(WorkQueue.defaults()).extracting(queue -> queue.name().in("de"))
                .containsExactly("Fehlt", "In Arbeit", "Zu überprüfen", "Probleme");
        assertThat(WorkQueue.defaults()).extracting(queue -> queue.name().in("ja"))
                .containsExactly("未着手", "作業中", "要確認", "問題あり");
        assertThat(WorkQueue.defaults()).allSatisfy(queue -> assertThat(queue.activities()).isEmpty());
        assertThat(List.of(ProgressState.MISSING, ProgressState.IN_PROGRESS, ProgressState.ATTENTION,
                ProgressState.PROBLEM)).extracting(WorkQueue::defaultId)
                .containsExactly("missing", "in-progress", "attention", "problem");
        assertThatThrownBy(() -> WorkQueue.defaultId(ProgressState.DONE)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("DONE is not open work and has no queue");
        assertThatThrownBy(() -> WorkQueue.defaultId(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("state");
        assertThatThrownBy(() -> WorkQueue.defaults().add(WorkQueue.defaults().getFirst()))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
