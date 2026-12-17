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

package de.splatgames.parison.server.identity.profile.service;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.profile.dto.ProfileViews;
import de.splatgames.parison.server.identity.profile.persistence.ProjectProfileEntity;
import de.splatgames.parison.server.identity.profile.persistence.ProjectProfileRepository;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.releases.service.News;
import de.splatgames.parison.server.workspace.project.service.ProjectLanguageStore;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Keeps each person's profile in a project: the activities they chose, how far onboarding got, and where they left
 * off.
 *
 * <h2>What it holds</h2>
 * <ul>
 *   <li><b>Activities</b> are what the person does in the project, each named by its module as
 *       {@code <module id>:<activity id>}. They stay when a module is turned off, so turning it on again finds the
 *       choice. {@code null} means the person never chose: everything is open to them.</li>
 *   <li><b>Onboarding</b> remembers when the person finished it, which activities it asked about and which modules'
 *       questions it showed, so it asks again only about what is new.</li>
 *   <li><b>The language of source-language activities.</b> When the person chooses activities and, among those of
 *       the project's enabled modules, at least one is done in the source language and none per language, and the
 *       person has no language focus yet, the project's source language becomes their focus: they are not asked for
 *       a language they do not choose.</li>
 *   <li><b>The resume point</b> is the latest place a module's view reported, with the view's words for it and the
 *       intent that opens the view there again. Views report it at most every few seconds; the latest one wins.</li>
 *   <li>The answer also carries the person's {@linkplain PreferenceService preferences} in the project and what the
 *       person who added them {@linkplain ProjectService#suggestionFor(UUID, UserEntity) suggested}.</li>
 * </ul>
 * Nothing in the profile is a permission, and nobody but the person reads it.
 *
 * <h2>Access</h2>
 * Every method needs the project role {@code VIEWER}; a user who is no member gets {@code 404}.
 *
 * <p>The service is thread-safe. Two changes at the same moment are applied one after the other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProfileService {

    /**
     * The most entries of a resume point's intent.
     */
    public static final int MAX_INTENT_ENTRIES = 32;

    /**
     * The longest value of a resume point's intent.
     */
    public static final int MAX_INTENT_VALUE_LENGTH = 512;

    /**
     * The most values of a resume point's label.
     */
    public static final int MAX_LABEL_VALUES = 16;

    /**
     * The longest key of a resume point's label, and the longest text value in it.
     */
    public static final int MAX_LABEL_LENGTH = 200;

    /**
     * A key of an intent or of a label's values.
     */
    private static final Pattern KEY = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,63}");

    /**
     * A language tag in a label value the host formats.
     */
    private static final Pattern LANGUAGE_TAG = Pattern.compile("[A-Za-z]{2,3}(?:-[A-Za-z0-9]{1,8})*");

    /**
     * The longest language tag in a label value the host formats.
     */
    private static final int MAX_LANGUAGE_TAG_LENGTH = 35;

    /**
     * The key of the language focus in the shell's preferences.
     */
    private static final String LANGUAGE_KEY = "language";

    /**
     * How often a change is tried when another change of the same profile wins the race.
     */
    private static final int ATTEMPTS = 4;

    /**
     * Builds stored resume points.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Stores the profiles.
     */
    @NotNull
    private final ProjectProfileRepository profiles;

    /**
     * Reads the person's preferences.
     */
    @NotNull
    private final PreferenceService preferences;

    /**
     * Checks project access and reads suggestions.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Reads the declarations of the installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Reads the project's languages.
     */
    @NotNull
    private final ProjectLanguageStore languages;

    /**
     * Runs each attempt of a change in its own transaction.
     */
    @NotNull
    private final TransactionTemplate transaction;

    /**
     * The source of timestamps and row ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Records that a person who finished onboarding was introduced to the modules, so their earlier news is no news.
     */
    @NotNull
    private final News news;

    /**
     * Creates the service.
     *
     * @param profiles     stores the profiles
     * @param preferences  reads the person's preferences
     * @param projects     checks project access and reads suggestions
     * @param registry     reads the declarations of the installed modules
     * @param languages    reads the project's languages
     * @param transactions begins the transactions of changes
     * @param clock        the source of timestamps and row ids
     * @param news         records that a person was introduced to modules by onboarding
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProfileService(@NotNull final ProjectProfileRepository profiles,
                          @NotNull final PreferenceService preferences,
                          @NotNull final ProjectService projects,
                          @NotNull final ModuleRegistry registry,
                          @NotNull final ProjectLanguageStore languages,
                          @NotNull final PlatformTransactionManager transactions,
                          @NotNull final Clock clock,
                          @NotNull final News news) {
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.preferences = Objects.requireNonNull(preferences, "preferences");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.languages = Objects.requireNonNull(languages, "languages");
        this.transaction = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.clock = Objects.requireNonNull(clock, "clock");
        this.news = Objects.requireNonNull(news, "news");
    }

    /**
     * Returns the user's profile in a project.
     *
     * @param projectId the project
     * @param user      the acting user
     * @return the profile; an empty one if the user never changed it
     * @throws ApiException with status 404 if the project does not exist or the user is no member
     */
    @NotNull
    @Transactional(readOnly = true)
    public ProfileViews.Profile get(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        return this.describe(projectId, user,
                this.profiles.findByProjectIdAndUserId(projectId, user.id()).orElse(null));
    }

    /**
     * Changes the user's activities, onboarding state or both.
     *
     * <p>Finishing a project's onboarding for the first time, and being asked about a module for the first time,
     * introduces the person to the project's modules: their news up to the running versions is recorded as heard.
     *
     * @param projectId the project
     * @param change    the change
     * @param user      the acting user
     * @return the profile after the change
     * @throws ApiException with status 404 if the project does not exist or the user is no member, 422 if an
     *                      activity id or a module id is malformed or there are too many
     */
    @NotNull
    public ProfileViews.Profile update(@NotNull final UUID projectId,
                                       @NotNull final ProfileViews.UpdateProfile change,
                                       @NotNull final UserEntity user) {
        final List<String> activities = ProfileRules.activities(change.activities());
        final ProfileViews.UpdateOnboarding onboarding = change.onboarding();
        final List<String> asked = onboarding == null ? null : ProfileRules.asked(onboarding.asked());
        final List<String> askedModules = onboarding == null ? null : ProfileRules.modules(onboarding.askedModules());
        final Set<String> introduced = new LinkedHashSet<>();
        final ProfileViews.Profile changed = this.change(projectId, user, profile -> {
            introduced.clear();
            final Instant now = this.clock.instant();
            if (activities != null) {
                profile.choose(JsonText.writeStrings(activities), now);
            }
            if (onboarding != null) {
                Instant completed = profile.onboardingCompletedAt();
                if (Boolean.TRUE.equals(onboarding.completed()) && completed == null) {
                    completed = now;
                    this.projects.modules(projectId, user).forEach(module -> introduced.add(module.moduleId()));
                } else if (Boolean.FALSE.equals(onboarding.completed())) {
                    completed = null;
                }
                profile.onboarding(completed, asked == null ? profile.onboardingAsked()
                        : JsonText.writeStrings(asked), now);
                if (askedModules != null) {
                    final List<String> before = JsonText.readStrings(profile.onboardingAskedModules());
                    askedModules.stream().filter(module -> before == null || !before.contains(module))
                            .forEach(introduced::add);
                    profile.askedModules(JsonText.writeStrings(askedModules), now);
                }
            }
        });
        if (!introduced.isEmpty()) {
            this.news.introduce(user.id(), introduced);
        }
        if (activities != null && this.answerSourceLanguage(projectId, activities, changed, user)) {
            return this.get(projectId, user);
        }
        return changed;
    }

    /**
     * Takes the project's source language as the person's language focus when their chosen activities call for it.
     *
     * <p>Only the activities of modules that are installed, active and enabled in the project count. The focus is set
     * when at least one of them is done in the source language, none is done per language, the person has no focus,
     * and the project has a source language.
     *
     * @param projectId  the project
     * @param activities the chosen activities
     * @param profile    the profile after the change, with the person's preferences
     * @param user       the person
     * @return whether the focus was set
     */
    private boolean answerSourceLanguage(@NotNull final UUID projectId,
                                         @NotNull final List<String> activities,
                                         @NotNull final ProfileViews.Profile profile,
                                         @NotNull final UserEntity user) {
        final JsonNode shell = profile.preferences().get(ProfileRules.SHELL);
        if (shell != null && shell.hasNonNull(LANGUAGE_KEY)) {
            return false;
        }
        boolean inSource = false;
        for (final String activity : activities) {
            final int colon = activity.indexOf(':');
            final String module = activity.substring(0, colon);
            if (!this.projects.uses(projectId, module)) {
                continue;
            }
            final Optional<ActivityDefinition> declared = this.registry.find(ModuleId.of(module))
                    .filter(installed -> installed.state() == InstalledModule.State.ACTIVE)
                    .map(InstalledModule::definition)
                    .flatMap(definition -> definition.activity(activity.substring(colon + 1)));
            if (declared.isEmpty()) {
                continue;
            }
            if (declared.get().perLanguage()) {
                return false;
            }
            inSource |= declared.get().inSourceLanguage();
        }
        final Optional<String> source = this.languages.read(projectId).languages().source();
        if (!inSource || source.isEmpty()) {
            return false;
        }
        final ObjectNode patch = MAPPER.createObjectNode();
        patch.put(LANGUAGE_KEY, source.get());
        this.preferences.patch(projectId, ProfileRules.SHELL, ProfileRules.SHELL, patch, user);
        return true;
    }

    /**
     * Replaces the user's resume point in a project.
     *
     * @param projectId the project
     * @param point     the resume point, or {@code null} to remove it
     * @param user      the acting user
     * @return the profile after the change
     * @throws ApiException with status 404 if the project does not exist or the user is no member, 422 if the point
     *                      breaks a rule
     */
    @NotNull
    public ProfileViews.Profile resume(@NotNull final UUID projectId,
                                       @Nullable final ProfileViews.ResumePoint point,
                                       @NotNull final UserEntity user) {
        final String stored = point == null ? null : JsonText.write(checked(point));
        return this.change(projectId, user, profile -> profile.resumeAt(stored, this.clock.instant()));
    }

    /**
     * Applies a change to the user's profile, creating it if needed, and retries when a concurrent change wins.
     *
     * @param projectId the project
     * @param user      the acting user
     * @param change    changes the profile
     * @return the profile after the change
     * @throws ApiException with status 404 if the project does not exist or the user is no member
     */
    @NotNull
    private ProfileViews.Profile change(@NotNull final UUID projectId,
                                        @NotNull final UserEntity user,
                                        @NotNull final Consumer<ProjectProfileEntity> change) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        RuntimeException lost = null;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            try {
                return Objects.requireNonNull(this.transaction.execute(status -> {
                    final ProjectProfileEntity profile = this.profiles.findByProjectIdAndUserId(projectId, user.id())
                            .orElseGet(() -> new ProjectProfileEntity(UUID.fromString(OrderedIds.next(this.clock)),
                                    projectId, user.id(), this.clock.instant()));
                    change.accept(profile);
                    return this.describe(projectId, user, this.profiles.saveAndFlush(profile));
                }));
            } catch (final DataIntegrityViolationException | ObjectOptimisticLockingFailureException exception) {
                lost = exception;
            }
        }
        throw Objects.requireNonNull(lost, "lost");
    }

    /**
     * Describes a profile.
     *
     * @param projectId the project
     * @param user      the person
     * @param profile   the stored profile, or {@code null} if there is none
     * @return the body
     */
    @NotNull
    private ProfileViews.Profile describe(@NotNull final UUID projectId,
                                          @NotNull final UserEntity user,
                                          @Nullable final ProjectProfileEntity profile) {
        final Map<String, JsonNode> preferences = this.preferences.all(projectId, user);
        final ProjectService.Suggestion suggestion = this.projects.suggestionFor(projectId, user);
        final ProfileViews.Suggestion suggested = suggestion == null ? null
                : new ProfileViews.Suggestion(suggestion.activities(), suggestion.language(), suggestion.team());
        if (profile == null) {
            return new ProfileViews.Profile(null, preferences, null, new ProfileViews.Onboarding(null, List.of(),
                    List.of()), suggested, null);
        }
        return new ProfileViews.Profile(JsonText.readStrings(profile.activities()), preferences,
                resumeOf(profile), new ProfileViews.Onboarding(profile.onboardingCompletedAt(),
                        Objects.requireNonNull(JsonText.readStrings(profile.onboardingAsked()), "asked"),
                        Objects.requireNonNull(JsonText.readStrings(profile.onboardingAskedModules()),
                                "askedModules")),
                suggested, profile.updatedAt());
    }

    /**
     * Reads the stored resume point of a profile.
     *
     * @param profile the profile
     * @return the point, or {@code null} if there is none or it cannot be read
     */
    @Nullable
    private static ProfileViews.ResumePoint resumeOf(@NotNull final ProjectProfileEntity profile) {
        final String stored = profile.resume();
        if (stored == null) {
            return null;
        }
        final JsonNode tree = JsonText.read(stored);
        final Map<String, String> intent = new LinkedHashMap<>();
        tree.path("intent").properties().forEach(entry -> intent.put(entry.getKey(), entry.getValue().asString()));
        final Map<String, JsonNode> values = new LinkedHashMap<>();
        tree.path("label").path("values").properties().forEach(entry -> values.put(entry.getKey(),
                entry.getValue()));
        return new ProfileViews.ResumePoint(tree.path("module").asString(),
                UUID.fromString(tree.path("document").asString()),
                new ProfileViews.Label(tree.path("label").path("key").asString(),
                        Collections.unmodifiableMap(values)),
                Collections.unmodifiableMap(intent), profile.resumeAt());
    }

    /**
     * Tells whether a label value is one the host formats in the interface language: exactly
     * {@code {"kind":"language","tag":"<language tag>"}}, which the host shows as the language's name.
     *
     * @param value the value
     * @return whether it is such a value
     */
    private static boolean hostFormatted(@NotNull final JsonNode value) {
        if (!value.isObject() || value.size() != 2) {
            return false;
        }
        final JsonNode kind = value.get("kind");
        final JsonNode tag = value.get("tag");
        return kind != null && kind.isString() && "language".equals(kind.asString()) && tag != null && tag.isString()
                && tag.asString().length() <= MAX_LANGUAGE_TAG_LENGTH && LANGUAGE_TAG.matcher(tag.asString()).matches();
    }

    /**
     * Checks a resume point and builds its stored form.
     *
     * @param point the point
     * @return the stored form, without the time
     * @throws ApiException with status 422 if the point breaks a rule
     */
    @NotNull
    private static ObjectNode checked(@NotNull final ProfileViews.ResumePoint point) {
        if (point.module() == null || !ModuleId.isValid(point.module())) {
            throw ApiException.invalid("The resume point names no valid module; send the id of the module whose "
                    + "view reports it");
        }
        if (point.document() == null) {
            throw ApiException.invalid("The resume point names no document");
        }
        final ProfileViews.Label label = point.label();
        if (label == null || label.key() == null || label.key().isBlank()
                || label.key().length() > MAX_LABEL_LENGTH) {
            throw ApiException.invalid("The resume point's label needs a key of 1 to " + MAX_LABEL_LENGTH
                    + " characters in the module's strings");
        }
        final ObjectNode stored = MAPPER.createObjectNode();
        stored.put("module", point.module());
        stored.put("document", point.document().toString());
        final ObjectNode labelNode = stored.putObject("label");
        labelNode.put("key", label.key());
        final ObjectNode values = labelNode.putObject("values");
        final Map<String, JsonNode> given = Optional.ofNullable(label.values()).orElse(Map.of());
        if (given.size() > MAX_LABEL_VALUES) {
            throw ApiException.invalid("The resume point's label has " + given.size() + " values; the maximum is "
                    + MAX_LABEL_VALUES);
        }
        for (final Map.Entry<String, JsonNode> entry : given.entrySet()) {
            final JsonNode value = entry.getValue();
            final boolean text = value != null && value.isString() && value.asString().length() <= MAX_LABEL_LENGTH;
            if (!KEY.matcher(entry.getKey()).matches() || value == null
                    || !(text || value.isNumber() || hostFormatted(value))) {
                throw ApiException.invalid("The label value \"" + entry.getKey() + "\" is not a short text, a "
                        + "number or a value the host formats ({\"kind\":\"language\",\"tag\":\"<language tag>\"}) "
                        + "under a key of letters, digits, '_' and '-'");
            }
            values.set(entry.getKey(), value);
        }
        final Map<String, String> intent = Optional.ofNullable(point.intent()).orElse(Map.of());
        if (intent.size() > MAX_INTENT_ENTRIES) {
            throw ApiException.invalid("The resume point's intent has " + intent.size() + " entries; the maximum is "
                    + MAX_INTENT_ENTRIES);
        }
        final ObjectNode intentNode = stored.putObject("intent");
        for (final Map.Entry<String, String> entry : intent.entrySet()) {
            if (!KEY.matcher(entry.getKey()).matches() || entry.getValue() == null
                    || entry.getValue().length() > MAX_INTENT_VALUE_LENGTH) {
                throw ApiException.invalid("The intent entry \"" + entry.getKey() + "\" needs a key of letters, "
                        + "digits, '_' and '-' and a text of at most " + MAX_INTENT_VALUE_LENGTH + " characters");
            }
            intentNode.put(entry.getKey(), entry.getValue());
        }
        return stored;
    }
}
