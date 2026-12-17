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

/**
 * The REST controllers of exports, imports and the export log, version 1 of the API.
 *
 * <p>An archive holds {@code project.json}, Parison's own data of every document below {@code .parison/}, and the files
 * of the export format chosen per document type where the documents are in the project's folder tree,
 * {@code <folders>/<document>.<extension>} or {@code <folders>/<document>/}. The format files are for the developer's
 * own pipeline; an import reads only {@code project.json} and {@code .parison/}. Every export is recorded, and
 * {@link de.splatgames.parison.server.content.archive.service.export.ExportLog} lists the exports at
 * {@code /api/v1/exports}.
 *
 * <p>The {@code v1} in the package name is the API version, matching {@code /api/v1} in the paths. A new, incompatible
 * version of these endpoints goes into a sibling package {@code web.v2} with its own controllers, and this package
 * stays as it is, so clients of version 1 keep working. The feature's {@code dto} records are shared by its services
 * and every API version; a version that needs a different shape for a body declares its own records in
 * {@code web.v2.dto} and leaves the shared ones unchanged. Controllers translate between HTTP and the feature's
 * services and records, and import nothing from its persistence layer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.archive.web.v1.ArchiveController
 * @see de.splatgames.parison.server.content.archive.web.v1.ExportLogController
 */
package de.splatgames.parison.server.content.archive.web.v1;
