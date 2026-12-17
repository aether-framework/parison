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

package de.splatgames.parison.server.identity.profile.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The request and response bodies of the profile and preference endpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.identity.profile.web.v1.ProfileController
 * @see de.splatgames.parison.server.identity.profile.web.v1.PersonPreferenceController
 */
public final class ProfileViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private ProfileViews() {
    }

    /**
     * The person's profile in a project.
     *
     * @param activities  the chosen activities, or {@code null} while the person has not chosen
     * @param preferences the person's preferences in the project, by namespace
     * @param resume      the latest resume point, or {@code null} if there is none
     * @param onboarding  how far onboarding got
     * @param suggestion  what the person who added them suggested, or {@code null} if nobody suggested anything
     * @param updatedAt   when the profile last changed, or {@code null} if the person has never changed it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectProfile", description = "What the signed-in person told Parison about how they work in a "
            + "project, and where they left off. It is the person's own: other members never see it, and nothing in "
            + "it is a permission.")
    public record Profile(
            @Schema(description = "The activities the person chose, each as '<module id>:<activity id>'. Null while "
                    + "the person has not chosen, which means everything is open to them; an empty list means they "
                    + "chose none.", example = "[\"acme.quests:write-quests\"]", nullable = true)
            @Nullable @Unmodifiable List<String> activities,
            @Schema(description = "The person's preferences in this project, one JSON object per namespace: 'shell' "
                    + "for the shell's own, such as the language focus under 'language', and module ids for the "
                    + "modules'. A namespace with nothing stored is absent.",
                    example = "{\"shell\":{\"language\":\"ja\"}}")
            @NotNull @Unmodifiable Map<String, JsonNode> preferences,
            @Schema(description = "Where the person was last working in the project, as a view reported it; null if "
                    + "no view reported one.", nullable = true) @Nullable ResumePoint resume,
            @Schema(description = "How far onboarding got.") @NotNull Onboarding onboarding,
            @Schema(description = "What the person who added the member suggested they would do; a suggestion to "
                    + "show, never a choice. Null if nothing was suggested.", nullable = true)
            @Nullable Suggestion suggestion,
            @Schema(description = "When the profile last changed; null if the person never changed it.",
                    nullable = true) @Nullable Instant updatedAt) {
    }

    /**
     * How far onboarding got for a person in a project.
     *
     * @param completedAt  when the person finished it, or {@code null} if they have not
     * @param asked        the activities it already asked about
     * @param askedModules the modules whose questions it already showed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Onboarding", description = "How far onboarding got for the person in the project.")
    public record Onboarding(
            @Schema(description = "When the person finished onboarding; null if they have not, or skipped it.",
                    nullable = true) @Nullable Instant completedAt,
            @Schema(description = "The activities onboarding already asked about, each as '<module id>:<activity "
                    + "id>', so it asks again only about activities that are new.",
                    example = "[\"acme.quests:write-quests\"]")
            @NotNull @Unmodifiable List<String> asked,
            @Schema(description = "The modules whose onboarding questions the person was already shown, by module "
                    + "id, so a module turned on later, or one that asks something new, is asked about once.",
                    example = "[\"acme.quests\"]")
            @NotNull @Unmodifiable List<String> askedModules) {
    }

    /**
     * The body that changes a person's profile in a project.
     *
     * @param activities the chosen activities, or {@code null} to keep them
     * @param onboarding the change of the onboarding state, or {@code null} to keep it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "UpdateProjectProfile", description = "Changes the activities, the onboarding state or both. A "
            + "field that is absent or null stays as it is.")
    public record UpdateProfile(
            @Schema(description = "The activities the person chose, each as '<module id>:<activity id>', at most "
                    + "256; duplicates count once. An empty list means the person chose none. Absent or null keeps "
                    + "the choice.", example = "[\"acme.quests:write-quests\"]", nullable = true)
            @Nullable List<String> activities,
            @Schema(description = "The change of the onboarding state; absent or null keeps it.", nullable = true)
            @Nullable UpdateOnboarding onboarding) {
    }

    /**
     * The change of an onboarding state.
     *
     * @param completed {@code true} to mark onboarding finished, {@code false} to mark it unfinished, {@code null} to
     *                  keep it
     * @param asked     the activities onboarding asked about, or {@code null} to keep them
     * @param askedModules the modules whose questions onboarding showed, or {@code null} to keep them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "UpdateOnboarding", description = "Changes how far onboarding got.")
    public record UpdateOnboarding(
            @Schema(description = "True marks onboarding finished now (an earlier finish is kept), false marks it "
                    + "unfinished, so it runs again; absent or null keeps it.", nullable = true)
            @Nullable Boolean completed,
            @Schema(description = "The activities onboarding asked about, at most 1024, replacing the list; absent "
                    + "or null keeps it.", example = "[\"acme.quests:write-quests\"]", nullable = true)
            @Nullable List<String> asked,
            @Schema(description = "The modules whose onboarding questions the person was shown, by module id, at "
                    + "most 256, replacing the list; absent or null keeps it.", example = "[\"acme.quests\"]",
                    nullable = true)
            @Nullable List<String> askedModules) {

        /**
         * Creates a change that keeps the modules asked about.
         *
         * @param completed {@code true} to mark onboarding finished, {@code false} to mark it unfinished,
         *                  {@code null} to keep it
         * @param asked     the activities onboarding asked about, or {@code null} to keep them
         */
        public UpdateOnboarding(@Nullable final Boolean completed, @Nullable final List<String> asked) {
            this(completed, asked, null);
        }
    }

    /**
     * Where a person was last working: the view's words for it and how to open the view there again.
     *
     * @param module   the module whose view reported the point
     * @param document the document
     * @param label    the view's words for the place
     * @param intent   what to hand the view when it opens there again
     * @param at       when the point was reported; ignored in a request
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ResumePoint", description = "Where the person was last working in the project, as a module's "
            + "view reported it, so the start page can offer to continue there.")
    public record ResumePoint(
            @Schema(description = "The id of the module whose view reported the point.", example = "acme.quests",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String module,
            @Schema(description = "The document the view showed.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable UUID document,
            @Schema(description = "The view's words for the place: a key in the module's strings with its values.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Label label,
            @Schema(description = "What the view needs to open at the place again: up to 32 entries of short text. "
                    + "The keys 'queue' and 'scope' are the shell's; the module adds its own.",
                    example = "{\"queue\":\"open-quests\",\"quest\":\"q-17\"}") @Nullable Map<String, String> intent,
            @Schema(description = "When the view reported the point; set by the server.", nullable = true,
                    accessMode = Schema.AccessMode.READ_ONLY) @Nullable Instant at) {
    }

    /**
     * Words a module's view chose, as a key in its strings with the values to put in.
     *
     * @param key    the key in the module's strings
     * @param values the values, each a string, a number, or a value the host formats in the interface language
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "MessageRef", description = "A key in a module's strings with the values to put into it.")
    public record Label(
            @Schema(description = "The key, at most 200 characters.", example = "resume.quest",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String key,
            @Schema(description = "The values, at most 16, each a short text, a number, or a value the host formats "
                    + "in the interface language: {\"kind\":\"language\",\"tag\":\"de\"} is shown as the language's "
                    + "name, so a stored label is not frozen in one language.",
                    example = "{\"done\":37,\"total\":155}") @Nullable Map<String, JsonNode> values) {
    }

    /**
     * What the person who added a member suggested they would do.
     *
     * @param activities the suggested activities
     * @param language   the suggested language, or {@code null} for none
     * @param team       the name of the team the suggestion comes from, or {@code null} if the person who added the
     *                   member made it; ignored in a request
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Suggestion", description = "What the person who added a member suggested they would do in the "
            + "project. Onboarding offers it; the member chooses, and may change their choice at any time.")
    public record Suggestion(
            @Schema(description = "The suggested activities, each as '<module id>:<activity id>', at most 256.",
                    example = "[\"acme.quests:write-quests\"]") @Nullable List<String> activities,
            @Schema(description = "The suggested language focus as a BCP 47 tag; null for none.", example = "ja",
                    nullable = true) @Nullable String language,
            @Schema(description = "The name of the team the suggestion comes from, when the person reaches the "
                    + "project through a team that suggests what its people do and nobody suggested anything to "
                    + "them in person; null otherwise. Set by the server.", example = "Translators DE",
                    nullable = true, accessMode = Schema.AccessMode.READ_ONLY)
            @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable String team) {

        /**
         * Creates a suggestion made in person.
         *
         * @param activities the suggested activities
         * @param language   the suggested language, or {@code null} for none
         */
        public Suggestion(@Nullable final List<String> activities, @Nullable final String language) {
            this(activities, language, null);
        }
    }

    /**
     * The person's preferences that apply in every project.
     *
     * @param namespaces the preferences, one JSON object per namespace
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PersonPreferences", description = "The signed-in person's preferences that apply in every "
            + "project, one JSON object per namespace.")
    public record PersonPreferences(
            @Schema(description = "One JSON object per namespace: 'shell' or a module id. A namespace with nothing "
                    + "stored is absent.", example = "{\"acme.quests\":{\"compact\":true}}")
            @NotNull @Unmodifiable Map<String, JsonNode> namespaces) {
    }
}
