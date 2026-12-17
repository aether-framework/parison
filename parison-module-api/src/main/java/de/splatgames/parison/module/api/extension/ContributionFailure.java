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

package de.splatgames.parison.module.api.extension;

import de.splatgames.parison.module.api.ModuleId;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A contribution that failed while its host used it: which module contributed it, to which point, and what it threw.
 *
 * <p>{@link Contributed#call(java.util.function.Function)} reports every failure to the listener of the
 * contribution, see {@link Contributed#reportingTo(java.util.function.Consumer)}; an export lists them as skipped
 * contributions.
 *
 * <p>Instances are immutable and thread-safe as far as the cause is.
 *
 * @param contributor the module that contributed the extension
 * @param point       the id of the extension point, for example {@code acme.maps/spawn-kinds@1}
 * @param cause       what the extension threw
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Contributed
 */
public record ContributionFailure(@NotNull ModuleId contributor, @NotNull String point, @NotNull Throwable cause) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ContributionFailure {
        Objects.requireNonNull(contributor, "contributor");
        Objects.requireNonNull(point, "point");
        Objects.requireNonNull(cause, "cause");
    }

    /**
     * Describes the failure in one sentence.
     *
     * @return for example {@code The contribution of acme.npc to acme.maps/spawn-kinds@1 failed:
     *         java.lang.IllegalStateException: no cast}
     */
    @NotNull
    public String message() {
        return "The contribution of " + this.contributor + " to " + this.point + " failed: " + this.cause;
    }
}
