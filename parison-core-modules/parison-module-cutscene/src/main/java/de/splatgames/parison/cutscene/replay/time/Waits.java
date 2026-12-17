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

package de.splatgames.parison.cutscene.replay.time;

import de.splatgames.parison.cutscene.replay.fold.Thing;
import de.splatgames.parison.cutscene.replay.fold.Touches;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;

/**
 * Who a step waits for, whatever the person wrote: until an earlier one has ended that changes something the step
 * reads or changes, and until an earlier one has started that reads something the step changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Waits {

    /**
     * When the last change of each thing is over. An earlier change is over before, as the last one waited for it.
     */
    @NotNull
    private final Map<Thing, Entry> changes = new HashMap<>();

    /**
     * When the steps have started that read a thing since it was last changed.
     */
    @NotNull
    private final Map<Thing, List<Entry>> readers = new HashMap<>();

    /**
     * When the steps have started that may read anything.
     */
    @NotNull
    private final List<Entry> allReaders = new ArrayList<>();

    /**
     * When the last steps are over that may change anything.
     */
    @NotNull
    private final List<Entry> allChanges = new ArrayList<>();

    /**
     * Creates it for the beginning of a scene, with nobody to wait for.
     */
    Waits() {
    }

    /**
     * Returns the same waits to go on with on another way.
     *
     * @return a copy
     */
    @NotNull
    Waits copy() {
        final Waits copy = new Waits();
        copy.changes.putAll(this.changes);
        this.readers.forEach((thing, entries) -> copy.readers.put(thing, new ArrayList<>(entries)));
        copy.allReaders.addAll(this.allReaders);
        copy.allChanges.addAll(this.allChanges);
        return copy;
    }

    /**
     * Returns what a step has to wait for.
     *
     * @param touches what it touches
     * @return the moments it may not start before
     */
    @NotNull
    List<Entry> before(@NotNull final Touches touches) {
        final List<Entry> before = new ArrayList<>();
        if (!touches.equals(Touches.NOTHING)) {
            before.addAll(this.allChanges);
        }
        if (touches.readsAll() || touches.changesAll()) {
            before.addAll(this.changes.values());
        } else {
            Stream.concat(touches.reads().stream(), touches.changes().stream()).distinct()
                    .filter(this.changes::containsKey).map(this.changes::get).forEach(before::add);
        }
        if (touches.changesAll()) {
            this.readers.values().forEach(before::addAll);
        } else {
            touches.changes().forEach(thing -> before.addAll(this.readers.getOrDefault(thing, List.of())));
        }
        if (touches.changesAll() || !touches.changes().isEmpty()) {
            before.addAll(this.allReaders);
        }
        return before;
    }

    /**
     * Returns when every change so far is over.
     *
     * @return the moments
     */
    @NotNull
    Collection<Entry> changes() {
        return Stream.concat(this.changes.values().stream(), this.allChanges.stream()).toList();
    }

    /**
     * Notes that a step reads.
     *
     * @param touches what it touches
     * @param step    its id
     * @param start   when it starts
     */
    void reads(@NotNull final Touches touches, @NotNull final String step, @NotNull final Instant start) {
        final Entry entry = new Entry(step, start);
        touches.reads().forEach(thing -> this.readers.computeIfAbsent(thing, id -> new ArrayList<>()).add(entry));
        if (touches.readsAll()) {
            this.allReaders.add(entry);
        }
    }

    /**
     * Notes that a step changes.
     *
     * @param touches what it touches
     * @param step    its id
     * @param end     when its changes count
     */
    void changes(@NotNull final Touches touches, @NotNull final String step, @NotNull final Instant end) {
        final Entry entry = new Entry(step, end);
        if (touches.changesAll()) {
            this.changes.clear();
            this.readers.clear();
            this.allReaders.clear();
            this.allChanges.clear();
            this.allChanges.add(entry);
        } else {
            touches.changes().forEach(thing -> {
                this.changes.put(thing, entry);
                this.readers.remove(thing);
            });
        }
    }

    /**
     * A moment to wait for.
     *
     * @param step the id of the step that brings it
     * @param at   the moment
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Entry(@NotNull String step, @NotNull Instant at) {
    }
}
