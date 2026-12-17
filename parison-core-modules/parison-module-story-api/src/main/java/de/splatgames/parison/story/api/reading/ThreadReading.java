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

package de.splatgames.parison.story.api.reading;

import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.story.api.story.StoryThread;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A thread of the story with the points that carry it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param thread the thread as it is stored
 * @param number its place in the story's list of threads, starting with 1
 * @param points its points in story order; the next point of the thread is the next one in the list
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ThreadReading(@NotNull StoryThread thread,
                            @Range(from = 1, to = Integer.MAX_VALUE) int number,
                            @NotNull @Unmodifiable List<DocumentRef> points) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or a point is {@code null}
     * @throws IllegalArgumentException if {@code number} is below 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ThreadReading {
        Objects.requireNonNull(thread, "thread");
        points = List.copyOf(points);
        if (number < 1) {
            throw new IllegalArgumentException("Threads are counted from 1, not " + number);
        }
    }

    /**
     * Returns what to call the thread in a list or a sentence.
     *
     * @return the name, or {@code #} and the number while it has none
     */
    @NotNull
    public String label() {
        return this.thread.name().isBlank() ? "#" + this.number : this.thread.name();
    }
}
