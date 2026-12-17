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


package de.splatgames.parison.module.api.format.view;

import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Maps a stored document to an export view, declared with
 * {@link de.splatgames.parison.module.api.document.DocumentSpec#exportView(ExportViewRef, String,
 * ExportViewMapper)}.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The mapper only reads; it returns a new view and changes nothing.</li>
 *   <li>It leaves out what the person marked as not exported, and resolves references through the context, so a
 *       format never sees ids it cannot name.</li>
 *   <li>It throws only for content it cannot map; the export then names the document and the message.</li>
 *   <li>It is called from any thread, also for several documents at once, and must be thread-safe.</li>
 * </ul>
 *
 * @param <T> the Java type of the document content
 * @param <V> the view record
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface ExportViewMapper<T, V extends Record> {

    /**
     * Maps one document to its view.
     *
     * @param document the document with its id, name and content
     * @param context  the project's documents, files and services, as the export reads them
     * @return the view
     */
    @NotNull
    V map(@NotNull final ProjectDocument<T> document, @NotNull final FormatContext context);
}
