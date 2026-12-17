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

package de.splatgames.parison.server.content.document.persistence;

import org.jetbrains.annotations.NotNull;

/**
 * How many stored documents of one type are in one data version, across every project.
 *
 * <p>Documents are upgraded to their module's current data version when they are opened, so a count below the current
 * version is the work an update left to do, and the data an older build of the module can no longer read once it is
 * done. The numbers are boxed because the query builds the record from a {@code count}, which is a {@link Long}.
 *
 * @param moduleId    the module id
 * @param typeName    the document type name within the module
 * @param dataVersion the data version the documents are stored in
 * @param documents   the number of documents
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentRepository#countDataVersions()
 */
public record DataVersionCount(@NotNull String moduleId,
                               @NotNull String typeName,
                               @NotNull Integer dataVersion,
                               @NotNull Long documents) {
}
