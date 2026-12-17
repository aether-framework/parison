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

package de.splatgames.parison.server.workspace.onboarding.dto;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The bodies of the onboarding endpoints: whether a person was welcomed on the server, and what a new project's
 * onboarding can take over from the project they worked in last.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.workspace.onboarding.web.v1.OnboardingController
 */
public final class OnboardingViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private OnboardingViews() {
    }

    /**
     * Whether the signed-in person was welcomed on the server.
     *
     * @param firstWelcomedAt when the person was first welcomed, or {@code null} if not yet
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Welcome", description = "Whether the signed-in person was welcomed on the server. Until they are, "
            + "the start shows them their first screen (a first project to set up, the onboarding of a project "
            + "they were added to, or a page saying nobody has added them yet) instead of the last project.")
    public record Welcome(
            @Schema(description = "When the person was first welcomed; null if not yet.", nullable = true)
            @Nullable Instant firstWelcomedAt) {
    }

    /**
     * What a project's onboarding can take over from the project the person worked in last.
     *
     * @param from       the project the answers come from, or {@code null} if no earlier answer fits
     * @param activities the person's activities there that fit this project, each {@code <module>:<activity>}
     * @param language   the person's language focus there, if this project has the language, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "OnboardingPrefill", description = "The answers a person gave in the project they worked in last, "
            + "narrowed to what fits this project, for onboarding to propose with one click ('In Starfall you "
            + "translate. Same here?'). Nothing is applied: the person confirms or changes it.")
    public record Prefill(
            @Schema(description = "The project the answers come from; null if the person has no earlier project "
                    + "whose answers fit.", nullable = true)
            @Nullable Source from,
            @ArraySchema(arraySchema = @Schema(description = "The person's activities in that project whose modules "
                    + "are turned on here and still declare them, each as '<module id>:<activity id>', in the "
                    + "order they were chosen. Empty if none fits."))
            @NotNull @Unmodifiable List<String> activities,
            @Schema(description = "The person's language focus in that project, as a BCP 47 tag, when this project "
                    + "ships the language too; null otherwise.", example = "ja", nullable = true)
            @Nullable String language) {

        /**
         * Validates the components and copies the activities.
         *
         * @throws NullPointerException if {@code activities} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Prefill {
            activities = List.copyOf(Objects.requireNonNull(activities, "activities"));
        }
    }

    /**
     * A project answers are taken over from.
     *
     * @param id   the project id
     * @param name the project's name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PrefillSource", description = "The project a person's earlier answers come from.")
    public record Source(
            @Schema(description = "The project id.") @NotNull UUID id,
            @Schema(description = "The project's name.", example = "Starfall") @NotNull String name) {
    }
}
