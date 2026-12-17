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


package de.splatgames.parison.module.api.check;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Checks a project as a whole and reports what is wrong across its documents, declared with
 * {@code ModuleSpec.check}.
 *
 * <p>Use a project check for rules no single document can answer: an export key used by two characters, two
 * characters walking into each other on the same path, a schedule stop nobody can reach. Parison runs it after a stored
 * change of a document of the types it watches and keeps what it reports in the project's problems list.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The check only reads and reports; it changes nothing and keeps nothing between runs.</li>
 *   <li>It reports every problem it finds, every time; the report replaces its previous one for the project.</li>
 *   <li>An exception ends the run, keeps the previous report and is reported against the module.</li>
 *   <li>The check is called from any thread, also for several projects at once, and must be thread-safe.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentCheck
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface ProjectCheck {

    /**
     * Checks the project.
     *
     * @param context the project's documents and services, and where to report
     */
    void check(@NotNull final CheckContext context);
}
