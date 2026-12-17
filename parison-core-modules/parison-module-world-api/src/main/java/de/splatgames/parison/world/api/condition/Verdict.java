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

package de.splatgames.parison.world.api.condition;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * What a condition term decided, with the reason a person reads in the explanation.
 *
 * <p>A term says why in a short sentence about this situation, such as "It is 14:00, between 08:00 and 18:00", so a
 * person who asks why a plan applies today sees the cause, not a bare yes or no.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param truth  the outcome
 * @param reason why, in the person's words
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Verdict(@NotNull Truth truth, @NotNull LocalizedText reason) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Verdict {
        Objects.requireNonNull(truth, "truth");
        Objects.requireNonNull(reason, "reason");
    }

    /**
     * Returns a verdict that the term holds.
     *
     * @param reason why
     * @return the verdict
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Verdict holds(@NotNull final LocalizedText reason) {
        return new Verdict(Truth.TRUE, reason);
    }

    /**
     * Returns a verdict that the term does not hold.
     *
     * @param reason why
     * @return the verdict
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Verdict fails(@NotNull final LocalizedText reason) {
        return new Verdict(Truth.FALSE, reason);
    }

    /**
     * Returns a verdict that the term cannot be decided.
     *
     * @param reason what is missing or broken
     * @return the verdict
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Verdict unknown(@NotNull final LocalizedText reason) {
        return new Verdict(Truth.UNKNOWN, reason);
    }

    /**
     * Returns a verdict from a boolean with a reason for each outcome.
     *
     * @param value    whether the term holds
     * @param ifTrue   the reason when it holds
     * @param ifFalse  the reason when it does not
     * @return the verdict
     * @throws NullPointerException if a reason is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Verdict of(final boolean value, @NotNull final LocalizedText ifTrue,
                             @NotNull final LocalizedText ifFalse) {
        return value ? holds(ifTrue) : fails(ifFalse);
    }
}
