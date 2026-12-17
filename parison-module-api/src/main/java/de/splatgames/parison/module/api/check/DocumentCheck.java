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

import de.splatgames.parison.module.api.format.ProjectDocument;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Checks one document of a type and reports what is wrong in it, declared with
 * {@link de.splatgames.parison.module.api.document.DocumentSpec#check(DocumentCheck)}.
 *
 * <p>Parison runs the check after every stored change of a document of the type, and again when a document of a type
 * its last run listed through {@link CheckContext#documents()} changes, is renamed, is trashed or comes back, also one
 * a service of another module listed for it; this holds after a restart and for a run that failed. Nothing else a run
 * reads is followed: a file read through {@link CheckContext#file(String)} or a contribution found through
 * {@link CheckContext#extensions()} that changes shows at the check's next run. Parison keeps what the check reports
 * in the project's problems list. A document check is the right choice
 * for anything that can be told from one document and what it points at, such as a missing portrait or a schedule
 * stop on a map that does not exist; a check across all documents of the project is a {@link ProjectCheck}.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The check only reads and reports; it changes nothing, also not the documents it reads, which other runs may
 *       share, and keeps nothing between runs.</li>
 *   <li>It reports every problem it finds, every time; the report replaces the previous one for the document.</li>
 *   <li>An exception ends the run, keeps the previous report and is reported against the module.</li>
 *   <li>The check is called from any thread, also for several documents at once, and must be thread-safe.</li>
 * </ul>
 *
 * @param <T> the Java type of the document content
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Problem
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface DocumentCheck<T> {

    /**
     * Checks one document.
     *
     * @param document the document with its id, name and content
     * @param context  the project's documents and services, and where to report
     */
    void check(@NotNull final ProjectDocument<T> document, @NotNull final CheckContext context);
}
