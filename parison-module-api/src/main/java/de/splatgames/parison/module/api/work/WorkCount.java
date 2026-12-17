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

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentSpec;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * How much of one {@link WorkQueue} is open in one document, optionally within one {@link WorkScope}.
 *
 * <p>A document type's {@linkplain DocumentSpec#work(java.util.function.Function) work function} returns the counts of
 * a document; Parison stores them when the document is saved and adds them up across documents for the start page:
 * {@snippet lang=java id=workCounts :
 * final List<WorkCount> counts = List.of(
 *         WorkCount.of("unplaced-spawns", 2),
 *         WorkCount.of("empty-chunks", WorkScope.of("Cave"), 5));
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #queue()} is the id of a queue the document type declares with
 *       {@link DocumentSpec#queue(WorkQueue)}. The record does not know the declarations; a count that names an
 *       undeclared queue is dropped when the document is saved, see
 *       {@link DocumentDefinition#workOf(Object, java.util.function.Consumer)}.</li>
 *   <li>{@link #count()} is at least 0. A count of 0 means "nothing open" and is the same as no count at all.</li>
 *   <li>Within the counts of one document, each queue appears at most once per scope; the whole document (no scope)
 *       counts as a scope of its own.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param queue the id of the queue, as declared on the document type
 * @param scope the part of the document the count is for; empty for the whole document
 * @param count how many items of the queue are open, at least 0
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorkQueue
 * @see DocumentSpec#work(java.util.function.Function)
 */
public record WorkCount(@NotNull String queue,
                        @NotNull Optional<WorkScope> scope,
                        @Range(from = 0, to = Integer.MAX_VALUE) int count) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code queue} or {@code scope} is {@code null}
     * @throws IllegalArgumentException if {@code count} is negative; the message names the queue
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WorkCount {
        Objects.requireNonNull(queue, "queue");
        Objects.requireNonNull(scope, "scope");
        if (count < 0) {
            throw new IllegalArgumentException("The work count of queue " + queue + " is negative (" + count
                    + "); count from 0");
        }
    }

    /**
     * Returns the count of a queue in the whole document.
     *
     * @param queue the id of the queue
     * @param count how many items are open, at least 0
     * @return the count
     * @throws NullPointerException if {@code queue} is {@code null}
     * @throws IllegalArgumentException if {@code count} is negative
     */
    @NotNull
    @Contract("_, _ -> new")
    public static WorkCount of(@NotNull final String queue, final int count) {
        return new WorkCount(queue, Optional.empty(), count);
    }

    /**
     * Returns the count of a queue in one part of the document.
     *
     * @param queue the id of the queue
     * @param scope the part of the document
     * @param count how many items are open there, at least 0
     * @return the count
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code count} is negative
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static WorkCount of(@NotNull final String queue, @NotNull final WorkScope scope, final int count) {
        return new WorkCount(queue, Optional.of(Objects.requireNonNull(scope, "scope")), count);
    }
}
