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

package de.splatgames.parison.server.content.document.guard;

import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.server.platform.modules.agent.scope.ModuleScope;
import de.splatgames.parison.server.platform.modules.agent.scope.ScopeWords;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;

/**
 * Says to an agent, in its own terms, why the scopes of a project refused its write.
 *
 * <p>A refusal names the first scope the call oversteps, what the limit allows there and what the call changes, and
 * whose limit it is:
 * <ul>
 *   <li>the person's own permission in the project, which the project's owners set: "Kenji may change only Japanese
 *       (ja) here, and so may this agent; this call changes German (de)." Nothing the person decides for the agent
 *       widens it, so the sentence does not point to the agent's settings;</li>
 *   <li>the agent's grant, which its person sets on the Agents page: "This agent may change only Japanese (ja) here;
 *       this call changes German (de)."</li>
 * </ul>
 * A change that touches a scope as a whole, such as a string's key that belongs to every language, is said as
 * "values every language shares". The sentences people read in the browser stay with the guard. Stateless and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentGuard
 */
final class AgentRefusals {

    /**
     * Not instantiable.
     */
    private AgentRefusals() {
    }

    /**
     * Says why an agent's write was refused.
     *
     * @param access   the agent's access
     * @param moduleId the module of the written document
     * @param touch    the scope values the refused changes touch, together
     * @param person   the name of the person the agent works for
     * @param scopes   finds a declared scope of the module by its id
     * @return the sentences
     */
    @NotNull
    static String sentence(@NotNull final EffectiveAccess access,
                           @NotNull final String moduleId,
                           @NotNull final ScopeTouch touch,
                           @NotNull final String person,
                           @NotNull final Function<String, Optional<ModuleScope>> scopes) {
        final Map<String, Set<String>> own = access.personScopes(moduleId);
        final Map<String, Set<String>> granted = access.agentScopes(moduleId);
        final Set<String> touched = new TreeSet<>(touch.whole());
        touched.addAll(touch.values().keySet());
        for (final String scopeId : touched) {
            final boolean whole = touch.whole().contains(scopeId);
            final Set<String> values = touch.values().getOrDefault(scopeId, Set.of());
            final String title = scopes.apply(scopeId).map(ModuleScope::title).orElse(scopeId)
                    .toLowerCase(Locale.ROOT);
            final Set<String> mine = own.get(scopeId);
            if (mine != null && (whole || !mine.containsAll(values))) {
                return person + " may change " + allowed(mine, title) + " here, and so may this agent; this call "
                        + "changes " + changed(whole, values, mine, title) + ". That limit is " + person + "'s own "
                        + "permission in this project, which the project's owners set. Leave these values out and "
                        + "send the others again.";
            }
            final Set<String> its = granted.get(scopeId);
            if (its != null && (whole || !its.containsAll(values))) {
                return "This agent may change " + allowed(its, title) + " here; this call changes "
                        + changed(whole, values, its, title) + ". " + person + " can widen the agent's " + title
                        + " values on the Agents page in Parison. Leave these values out and send the others again.";
            }
        }
        return "Neither this agent nor " + person + " may change these values here. Leave them out and send the "
                + "others again.";
    }

    /**
     * Says what a limit allows.
     *
     * @param allowed the allowed values
     * @param title   the scope's title, in lower case
     * @return the words, such as {@code only Japanese (ja)}
     */
    @NotNull
    private static String allowed(@NotNull final Set<String> allowed, @NotNull final String title) {
        return allowed.isEmpty() ? "no " + title + " value" : "only " + ScopeWords.values(allowed);
    }

    /**
     * Says what a call changes beyond a limit.
     *
     * @param whole   whether it touches the scope as a whole
     * @param values  the values it touches
     * @param allowed the allowed values
     * @param title   the scope's title, in lower case
     * @return the words, such as {@code German (de)} or {@code values every language shares}
     */
    @NotNull
    private static String changed(final boolean whole,
                                  @NotNull final Set<String> values,
                                  @NotNull final Set<String> allowed,
                                  @NotNull final String title) {
        if (whole) {
            return "values every " + title + " shares";
        }
        final Set<String> beyond = new TreeSet<>(values);
        beyond.removeAll(Objects.requireNonNull(allowed, "allowed"));
        return ScopeWords.values(beyond);
    }
}
