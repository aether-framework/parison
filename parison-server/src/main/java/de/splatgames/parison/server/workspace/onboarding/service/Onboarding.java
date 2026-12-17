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

package de.splatgames.parison.server.workspace.onboarding.service;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.profile.persistence.ProjectProfileEntity;
import de.splatgames.parison.server.identity.profile.persistence.ProjectProfileRepository;
import de.splatgames.parison.server.identity.profile.service.PreferenceService;
import de.splatgames.parison.server.identity.profile.service.ProfileRules;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.activity.persistence.ProjectVisitEntity;
import de.splatgames.parison.server.workspace.activity.persistence.ProjectVisitRepository;
import de.splatgames.parison.server.workspace.onboarding.dto.OnboardingViews;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectLanguageStore;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Keeps what onboarding needs on the server beyond a person's project profile.
 *
 * <h2>The welcome</h2>
 * A person is welcomed once on the server: after setup, joining through an invitation link, or a first sign-in through
 * a provider, the shell shows them their first screen and then marks them welcomed. Until then
 * {@link #welcome(UserEntity)} answers {@code null}, afterwards the time of the first mark; marking again changes
 * nothing. The mark is the person's own and no permission.
 *
 * <h2>Answers from the last project</h2>
 * When a person enters the onboarding of another project, {@link #prefill(UUID, UserEntity)} proposes what they
 * answered in the project they worked in last: of the projects they can still reach, visited latest first, the first
 * one in which they chose activities. Its activities are kept where their module is turned on in the new project and
 * still declares them; its language focus is kept where the new project ships that language. Nothing is written: the
 * person confirms the proposal, or changes it, in the onboarding.
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class Onboarding {

    /**
     * The key of the language focus in the shell's preferences.
     */
    private static final String LANGUAGE_KEY = "language";

    /**
     * Stores accounts and their welcome.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Reads when the person last visited which project.
     */
    @NotNull
    private final ProjectVisitRepository visits;

    /**
     * Reads the person's profiles.
     */
    @NotNull
    private final ProjectProfileRepository profiles;

    /**
     * Checks project access and reads the enabled modules.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Reads the person's language focus.
     */
    @NotNull
    private final PreferenceService preferences;

    /**
     * Reads the project's languages.
     */
    @NotNull
    private final ProjectLanguageStore languages;

    /**
     * Reads the declarations of the installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param users       stores accounts and their welcome
     * @param visits      reads when the person last visited which project
     * @param profiles    reads the person's profiles
     * @param projects    checks project access and reads the enabled modules
     * @param preferences reads the person's language focus
     * @param languages   reads the project's languages
     * @param registry    reads the declarations of the installed modules
     * @param clock       the source of timestamps
     * @throws NullPointerException if an argument is {@code null}
     */
    public Onboarding(@NotNull final UserRepository users,
                      @NotNull final ProjectVisitRepository visits,
                      @NotNull final ProjectProfileRepository profiles,
                      @NotNull final ProjectService projects,
                      @NotNull final PreferenceService preferences,
                      @NotNull final ProjectLanguageStore languages,
                      @NotNull final ModuleRegistry registry,
                      @NotNull final Clock clock) {
        this.users = Objects.requireNonNull(users, "users");
        this.visits = Objects.requireNonNull(visits, "visits");
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.preferences = Objects.requireNonNull(preferences, "preferences");
        this.languages = Objects.requireNonNull(languages, "languages");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns whether a person was welcomed on the server.
     *
     * @param user the person
     * @return the welcome, with {@code null} as its time if the person was not welcomed yet
     */
    @NotNull
    @Transactional(readOnly = true)
    public OnboardingViews.Welcome welcome(@NotNull final UserEntity user) {
        return new OnboardingViews.Welcome(this.users.firstWelcomedAt(user.id()).orElse(null));
    }

    /**
     * Marks a person welcomed, unless they were welcomed before.
     *
     * @param user the person
     * @return the welcome, with the time of the first mark
     */
    @NotNull
    @Transactional
    public OnboardingViews.Welcome markWelcomed(@NotNull final UserEntity user) {
        this.users.welcome(user.id(), this.clock.instant());
        return this.welcome(user);
    }

    /**
     * Proposes the answers of the project the person worked in last, narrowed to what fits a project.
     *
     * @param projectId the project the person is entering
     * @param user      the person
     * @return the proposal; one without a source project if no earlier answer fits
     * @throws ApiException with status 404 if the project does not exist or the person is no member
     */
    @NotNull
    @Transactional(readOnly = true)
    public OnboardingViews.Prefill prefill(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final ProjectLanguages here = this.languages.read(projectId).languages();
        for (final ProjectVisitEntity visit : this.visits.findByUserIdOrderByLastSeenAtDesc(user.id())) {
            final UUID earlier = visit.projectId();
            if (earlier.equals(projectId) || this.projects.roleOf(earlier, user).isEmpty()) {
                continue;
            }
            final ProjectProfileEntity profile = this.profiles.findByProjectIdAndUserId(earlier, user.id())
                    .orElse(null);
            final List<String> chosen = profile == null ? null : JsonText.readStrings(profile.activities());
            if (chosen == null) {
                continue;
            }
            final List<String> fitting = new ArrayList<>();
            for (final String activity : chosen) {
                if (this.fits(projectId, activity)) {
                    fitting.add(activity);
                }
            }
            final String language = this.languageIn(earlier, user);
            final String kept = language != null && here.contains(language) ? language : null;
            if (fitting.isEmpty() && kept == null) {
                return new OnboardingViews.Prefill(null, List.of(), null);
            }
            final ProjectEntity source = this.projects.get(earlier, user);
            return new OnboardingViews.Prefill(new OnboardingViews.Source(source.id(), source.name()), fitting, kept);
        }
        return new OnboardingViews.Prefill(null, List.of(), null);
    }

    /**
     * Tells whether an activity fits a project: its module is turned on there, active, and still declares it.
     *
     * @param projectId the project
     * @param activity  the activity, {@code <module id>:<activity id>}
     * @return whether it fits
     */
    private boolean fits(@NotNull final UUID projectId, @NotNull final String activity) {
        if (!ProfileRules.isActivity(activity)) {
            return false;
        }
        final int colon = activity.indexOf(':');
        final String module = activity.substring(0, colon);
        return this.projects.uses(projectId, module) && this.registry.find(ModuleId.of(module))
                .filter(installed -> installed.state() == InstalledModule.State.ACTIVE)
                .map(InstalledModule::definition)
                .flatMap(definition -> definition.activity(activity.substring(colon + 1)))
                .isPresent();
    }

    /**
     * Returns the person's language focus in a project.
     *
     * @param projectId the project
     * @param user      the person
     * @return the language tag, or {@code null} if the person has none
     */
    @Nullable
    private String languageIn(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        final JsonNode shell = this.preferences.all(projectId, user).get(ProfileRules.SHELL);
        final JsonNode language = shell == null ? null : shell.get(LANGUAGE_KEY);
        return language != null && language.isString() && ProfileRules.isLanguage(language.asString())
                ? language.asString() : null;
    }
}
