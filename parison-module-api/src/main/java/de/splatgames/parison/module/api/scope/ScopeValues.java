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
package de.splatgames.parison.module.api.scope;

import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Lists the values of a scope a project offers, for the screen where an owner narrows a person, a team or an agent.
 *
 * <p>The translation module lists the project's languages:
 * {@snippet lang=java id=listScopeValues :
 * module.scope(GlossaryApi.LANGUAGE)
 *         .title("Language")
 *         .values(context -> context.languages().languages().stream()
 *                 .map(language -> new ScopeValue(language, language))
 *                 .toList());
 * }
 *
 * <p>The list only helps people choose. A rule may keep a value the project no longer offers, and a resolver may report
 * values that are not listed; rules compare ids, nothing more.
 *
 * <p>The function is called from any thread, must be quick and free of side effects, and must be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScopeSpec
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface ScopeValues {

    /**
     * Lists the values a project offers.
     *
     * @param context the project
     * @return the values in the order people see them, each id once
     */
    @NotNull
    @Unmodifiable
    List<ScopeValue> values(@NotNull final ScopeContext context);
}
