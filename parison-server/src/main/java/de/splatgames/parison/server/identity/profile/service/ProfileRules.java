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
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.server.common.web.ApiException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The rules for what a person's profile holds: activity ids, language tags and preference namespaces.
 *
 * <p>Every check answers a value that breaks a rule with {@code 422} and a sentence that says what to send instead.
 * The project feature uses the same checks for what an inviter suggests, so a suggestion can always become a choice.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProfileRules {

    /**
     * The namespace of the shell's own preferences.
     */
    public static final String SHELL = "shell";

    /**
     * The most activities a profile or a suggestion holds: every activity of sixteen modules that each declare as
     * many as a module may, so a person who does all of the work of a large project can say so.
     */
    public static final int MAX_ACTIVITIES = 256;

    /**
     * The most activities onboarding keeps as asked about. The list is bookkeeping, not a choice: it grows with
     * every module a project ever turned on, and it must never keep a person from finishing onboarding.
     */
    public static final int MAX_ASKED = 1024;

    /**
     * The most modules onboarding keeps as asked about, for the reason {@link #MAX_ASKED} gives.
     */
    public static final int MAX_MODULES = 256;

    /**
     * The longest language tag kept, the length BCP 47 asks implementations to support at least.
     */
    public static final int MAX_LANGUAGE_LENGTH = 35;

    /**
     * An activity id within its module: lower-case letters a-z and digits with single inner hyphens, starting with
     * a letter, as modules declare them.
     */
    private static final Pattern LOCAL_ID = Pattern.compile("[a-z](?:-?[a-z0-9])*");

    /**
     * Prevents instantiation; the class only holds checks.
     */
    private ProfileRules() {
    }

    /**
     * Checks a list of activity ids, each {@code <module id>:<activity id>}.
     *
     * <p>Whether the module and the activity exist is not checked: a person keeps an activity of a module that is
     * turned off, so turning it on again finds the choice, and a suggestion may name a module installed later.
     *
     * @param activities the ids, or {@code null}
     * @return the ids in their order, each once; {@code null} if {@code activities} is {@code null}
     * @throws ApiException with status 422 if an id is malformed or there are more than {@value #MAX_ACTIVITIES}
     */
    @Nullable
    @Unmodifiable
    public static List<String> activities(@Nullable final List<String> activities) {
        return checkedActivities(activities, MAX_ACTIVITIES);
    }

    /**
     * Checks the activities onboarding asked about, each {@code <module id>:<activity id>}.
     *
     * @param asked the ids, or {@code null}
     * @return the ids in their order, each once; {@code null} if {@code asked} is {@code null}
     * @throws ApiException with status 422 if an id is malformed or there are more than {@value #MAX_ASKED}
     */
    @Nullable
    @Unmodifiable
    public static List<String> asked(@Nullable final List<String> asked) {
        return checkedActivities(asked, MAX_ASKED);
    }

    /**
     * Checks a list of activity ids against a limit.
     *
     * @param activities the ids, or {@code null}
     * @param max        the most ids the list may hold
     * @return the ids in their order, each once; {@code null} if {@code activities} is {@code null}
     * @throws ApiException with status 422 if an id is malformed or there are more than {@code max}
     */
    @Nullable
    @Unmodifiable
    private static List<String> checkedActivities(@Nullable final List<String> activities, final int max) {
        if (activities == null) {
            return null;
        }
        final Set<String> kept = new LinkedHashSet<>();
        for (final String activity : activities) {
            if (activity == null || !isActivity(activity)) {
                throw ApiException.invalid("\"" + activity + "\" is not an activity id; use the module id and the "
                        + "activity id joined by a colon, for example acme.quests:write-quests");
            }
            kept.add(activity);
        }
        if (kept.size() > max) {
            throw ApiException.invalid("There are " + kept.size() + " activities; the maximum is " + max);
        }
        return List.copyOf(new ArrayList<>(kept));
    }

    /**
     * Checks a list of module ids, such as the modules onboarding asked about.
     *
     * <p>Whether the modules are installed is not checked, for the reason {@link #activities(List)} gives.
     *
     * @param modules the ids, or {@code null}
     * @return the ids in their order, each once; {@code null} if {@code modules} is {@code null}
     * @throws ApiException with status 422 if an id is malformed or there are more than {@value #MAX_MODULES}
     */
    @Nullable
    @Unmodifiable
    public static List<String> modules(@Nullable final List<String> modules) {
        if (modules == null) {
            return null;
        }
        final Set<String> kept = new LinkedHashSet<>();
        for (final String module : modules) {
            if (module == null || !ModuleId.isValid(module)) {
                throw ApiException.invalid("\"" + module + "\" is not a module id; use an id such as acme.quests");
            }
            kept.add(module);
        }
        if (kept.size() > MAX_MODULES) {
            throw ApiException.invalid("There are " + kept.size() + " modules; the maximum is " + MAX_MODULES);
        }
        return List.copyOf(kept);
    }

    /**
     * Tells whether a text is a qualified activity id.
     *
     * @param activity the text
     * @return {@code true} for {@code <module id>:<activity id>}
     */
    public static boolean isActivity(@NotNull final String activity) {
        final int colon = activity.indexOf(':');
        if (colon < 0) {
            return false;
        }
        final String local = activity.substring(colon + 1);
        return ModuleId.isValid(activity.substring(0, colon)) && local.length() <= DocumentType.MAX_NAME_LENGTH
                && LOCAL_ID.matcher(local).matches();
    }

    /**
     * Checks a language tag.
     *
     * @param language the tag, or {@code null}
     * @return the tag as given, or {@code null} if {@code language} is {@code null}
     * @throws ApiException with status 422 if the tag is not a well-formed BCP 47 tag of at most
     *                      {@value #MAX_LANGUAGE_LENGTH} characters
     */
    @Nullable
    public static String language(@Nullable final String language) {
        if (language == null) {
            return null;
        }
        if (!isLanguage(language)) {
            throw ApiException.invalid("\"" + language + "\" is not a language tag; use a BCP 47 tag of at most "
                    + MAX_LANGUAGE_LENGTH + " characters such as en, ja or pt-BR");
        }
        return language;
    }

    /**
     * Tells whether a text is a language tag the server keeps.
     *
     * @param language the text
     * @return {@code true} for a well-formed BCP 47 tag of at most {@value #MAX_LANGUAGE_LENGTH} characters
     */
    public static boolean isLanguage(@NotNull final String language) {
        return language.length() <= MAX_LANGUAGE_LENGTH && ProgressFacet.isLanguageTag(language);
    }

    /**
     * Checks a preference namespace: {@value #SHELL} or a module id.
     *
     * @param namespace the namespace
     * @return the namespace
     * @throws ApiException with status 422 if it is neither
     */
    @NotNull
    public static String namespace(@NotNull final String namespace) {
        if (!SHELL.equals(namespace) && !ModuleId.isValid(namespace)) {
            throw ApiException.invalid("\"" + namespace + "\" is no preference namespace; use \"" + SHELL
                    + "\" or a module id such as acme.quests");
        }
        return namespace;
    }
}
