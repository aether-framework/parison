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
package de.splatgames.parison.cutscene.replay;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.replay.time.Timeline;
import de.splatgames.parison.cutscene.replay.time.Timeline.Change;
import de.splatgames.parison.cutscene.replay.time.Timeline.Moment;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Makes whole moments of a timeline again, as the browser does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Whole {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Whole() {
    }

    /**
     * Returns what is true before every step.
     *
     * @param timeline the timeline
     * @return the moments by the steps; a step builds only on earlier ones
     */
    @NotNull
    static Map<String, Moment> before(@NotNull final Timeline timeline) {
        final Map<String, Moment> moments = new LinkedHashMap<>();
        timeline.order().forEach(step -> moments.put(step, applied(timeline, moments,
                timeline.steps().get(step).before())));
        return moments;
    }

    /**
     * Returns what is true when the scene is over.
     *
     * @param timeline the timeline
     * @return the moment
     */
    @NotNull
    static Moment after(@NotNull final Timeline timeline) {
        return applied(timeline, before(timeline), timeline.after());
    }

    /**
     * Applies a change: what is gone is taken away first, then the rest is put in.
     *
     * @param timeline the timeline
     * @param moments  the moments that are whole already
     * @param change   the change
     * @return the moment
     */
    @NotNull
    private static Moment applied(@NotNull final Timeline timeline, @NotNull final Map<String, Moment> moments,
                                  @NotNull final Change change) {
        final Moment base = change.since().map(moments::get).orElse(timeline.start());
        assertThat(base).as("the moment before " + change.since()).isNotNull();
        final Map<String, Timeline.Person> people = new LinkedHashMap<>(base.people());
        final Map<String, VariableValue> facts = new LinkedHashMap<>(base.facts());
        final Map<String, Timeline.Sound> sounds = new LinkedHashMap<>(base.sounds());
        final Map<String, String> variant = new LinkedHashMap<>(base.variant());
        Optional<String> map = base.map();
        for (final String gone : change.gone().orElse(List.of())) {
            final int colon = gone.indexOf(':');
            final String part = colon < 0 ? gone : gone.substring(0, colon);
            if (part.equals("map")) {
                map = Optional.empty();
                continue;
            }
            final Map<String, ?> from = Map.of("people", people, "facts", facts, "sounds", sounds, "variant", variant)
                    .get(part);
            if (colon < 0) {
                from.clear();
            } else {
                assertThat(from.remove(gone.substring(colon + 1))).as(gone).isNotNull();
            }
        }
        change.people().ifPresent(people::putAll);
        change.facts().ifPresent(facts::putAll);
        change.sounds().ifPresent(sounds::putAll);
        change.variant().ifPresent(variant::putAll);
        return new Moment(change.map().isPresent() ? change.map() : map, people,
                facts, change.camera().orElse(base.camera()), sounds, variant, change.unsure().orElse(base.unsure()));
    }
}
