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

package de.splatgames.parison.module.api.service;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import java.util.Objects;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;

/**
 * The call of {@link ServiceCall#of(String, ServiceCaller, ProjectDocuments, Extensions)}: its given parts.
 *
 * <p>Instances are immutable and thread-safe as far as the documents and the answer of {@code elsewhere} are.
 *
 * @param project    the project's id
 * @param caller     who calls
 * @param documents  the host's documents the person may see
 * @param extensions the contributions to the host's extension points
 * @param services   the services of other modules the host's service may use
 * @param elsewhere  what answers {@link ServiceCall#elsewhere}
 * @author Erik Pförtner
 * @since 0.1.0
 */
record HeldServiceCall(@NotNull String project,
                       @NotNull ServiceCaller caller,
                       @NotNull ProjectDocuments documents,
                       @NotNull Extensions extensions,
                       @NotNull Services services,
                       @NotNull Elsewhere elsewhere) implements ServiceCall {

    /**
     * Asks {@link #elsewhere} the question.
     *
     * @param <T>   the content type
     * @param type  the type
     * @param holds the question
     * @return where it is held
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public <T> HeldElsewhere elsewhere(@NotNull final DocumentType<T> type,
                                       @NotNull final Predicate<? super T> holds) {
        return this.elsewhere.find(Objects.requireNonNull(type, "type"), Objects.requireNonNull(holds, "holds"));
    }

    /**
     * What answers the {@link ServiceCall#elsewhere} question of a held call: the call it was made from, or a fixed
     * answer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Elsewhere {

        /**
         * Tells where the project holds something.
         *
         * @param <T>   the content type
         * @param type  the type
         * @param holds the question
         * @return where it is held
         */
        @NotNull
        <T> HeldElsewhere find(@NotNull final DocumentType<T> type, @NotNull final Predicate<? super T> holds);
    }

    /**
     * The answer for a service of one module: questions about that module's types go on, others are refused.
     *
     * @param owner  the module that publishes the service
     * @param answer what answers the questions that go on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Owned(@NotNull ModuleId owner, @NotNull Elsewhere answer) implements Elsewhere {

        /**
         * Asks the question if the type is the publisher's.
         *
         * @param <T>   the content type
         * @param type  the type
         * @param holds the question
         * @return where it is held
         * @throws IllegalArgumentException if the type belongs to another module
         */
        @NotNull
        @Override
        public <T> HeldElsewhere find(@NotNull final DocumentType<T> type,
                                      @NotNull final Predicate<? super T> holds) {
            if (!type.module().equals(this.owner)) {
                throw new IllegalArgumentException("The service may ask only about the documents of " + this.owner
                        + ", not " + type);
            }
            return this.answer.find(type, holds);
        }
    }

    /**
     * The same answer to every question.
     *
     * @param held the answer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Answer(@NotNull HeldElsewhere held) implements Elsewhere {

        /**
         * The answer of a call that cannot tell.
         */
        @NotNull
        static final Answer NOWHERE = new Answer(HeldElsewhere.NOWHERE);

        /**
         * Returns the answer.
         *
         * @param <T>   the content type
         * @param type  the type, unused
         * @param holds the question, never asked
         * @return the answer
         */
        @NotNull
        @Override
        public <T> HeldElsewhere find(@NotNull final DocumentType<T> type,
                                      @NotNull final Predicate<? super T> holds) {
            return this.held;
        }
    }
}
