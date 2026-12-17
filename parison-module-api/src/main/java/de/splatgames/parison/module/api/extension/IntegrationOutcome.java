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

import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.view.ContributedViewFormat;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What running one integration against its target gave: the contributions and formats that fit, the reasons for those
 * that did not, or why the integration failed as a whole.
 *
 * <p>An integration that failed has no contributions, no formats and no refusals; its {@link #failure()} says why.
 * Otherwise every contribution and every format its {@code define} made is either among {@link #contributions()} or
 * {@link #formats()} or {@link #viewFormats()}, or explained in {@link #refused()}. The payload types that
 * accepted contributions bring with them are in {@link #payloads()}.
 *
 * <p>Instances are immutable and thread-safe as far as the contributions are.
 *
 * @param contributions the accepted contributions, in the order the integration made them
 * @param refused       why each refused contribution was refused, one sentence each, in the order they were made
 * @param failure       why the integration failed as a whole, or empty if it ran
 * @param formats       the accepted formats for the target's document types, in the order the integration
 *                      contributed them
 * @param viewFormats   the accepted formats for the target's export views, in the order the integration contributed
 *                      them
 * @param payloads      the payload types the accepted contributions declare themselves, each once, without those the
 *                      contributing module declares
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IntegrationDefinition#run(de.splatgames.parison.module.api.ModuleId, ModulePresence)
 */
public record IntegrationOutcome(@NotNull @Unmodifiable List<Contributed<?>> contributions,
                                 @NotNull @Unmodifiable List<String> refused,
                                 @NotNull Optional<String> failure,
                                 @NotNull @Unmodifiable List<ContributedFormat<?>> formats,
                                 @NotNull @Unmodifiable List<ContributedViewFormat<?>> viewFormats,
                                 @NotNull @Unmodifiable List<PayloadDefinition> payloads) {

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if a component is {@code null} or a list contains {@code null}
     * @throws IllegalArgumentException if {@code failure} is present while there are contributions, formats or
     *                                  refusals
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IntegrationOutcome {
        contributions = List.copyOf(Objects.requireNonNull(contributions, "contributions"));
        refused = List.copyOf(Objects.requireNonNull(refused, "refused"));
        Objects.requireNonNull(failure, "failure");
        formats = List.copyOf(Objects.requireNonNull(formats, "formats"));
        viewFormats = List.copyOf(Objects.requireNonNull(viewFormats, "viewFormats"));
        payloads = List.copyOf(Objects.requireNonNull(payloads, "payloads"));
        if (failure.isPresent() && (!contributions.isEmpty() || !refused.isEmpty() || !formats.isEmpty()
                || !viewFormats.isEmpty() || !payloads.isEmpty())) {
            throw new IllegalArgumentException("A failed integration has neither contributions nor refusals");
        }
    }

    /**
     * Creates the outcome of an integration that contributed no formats for export views.
     *
     * @param contributions the accepted contributions
     * @param refused       why each refused contribution was refused
     * @param failure       why the integration failed as a whole, or empty if it ran
     * @param formats       the accepted formats for the target's document types
     * @throws NullPointerException if an argument is {@code null} or a list contains {@code null}
     * @throws IllegalArgumentException if {@code failure} is present while there are contributions, formats or
     *                                  refusals
     */
    public IntegrationOutcome(@NotNull final List<Contributed<?>> contributions,
                              @NotNull final List<String> refused,
                              @NotNull final Optional<String> failure,
                              @NotNull final List<ContributedFormat<?>> formats) {
        this(contributions, refused, failure, formats, List.of(), List.of());
    }

    /**
     * Creates the outcome of an integration that contributed no formats.
     *
     * @param contributions the accepted contributions
     * @param refused       why each refused contribution was refused
     * @param failure       why the integration failed as a whole, or empty if it ran
     * @throws NullPointerException if an argument is {@code null} or a list contains {@code null}
     * @throws IllegalArgumentException if {@code failure} is present while there are contributions or refusals
     */
    public IntegrationOutcome(@NotNull final List<Contributed<?>> contributions,
                              @NotNull final List<String> refused,
                              @NotNull final Optional<String> failure) {
        this(contributions, refused, failure, List.of(), List.of(), List.of());
    }

    /**
     * Tells whether the integration failed as a whole.
     *
     * @return {@code true} if {@link #failure()} is present
     */
    public boolean failed() {
        return this.failure.isPresent();
    }
}
