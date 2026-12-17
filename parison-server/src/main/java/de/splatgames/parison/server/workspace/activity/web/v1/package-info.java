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
 * The REST controller of the change history, the recent documents and the daily activity, version 1 of the API.
 *
 * <p>{@link de.splatgames.parison.server.workspace.activity.service.ActivityRecorder} is called by the document rules
 * on every change and when a person opens a document; it writes the append-only change history and the per-user recent
 * documents. {@link de.splatgames.parison.server.workspace.activity.service.ActivityService} answers the questions of
 * the start page from both. {@link de.splatgames.parison.server.workspace.activity.service.DailyActivity} counts the
 * change history per local day, grouped by module, project, user or kind of change.
 * {@link de.splatgames.parison.server.workspace.activity.service.ProjectVisits} keeps the user's visits to a project
 * and counts what others changed since the previous one.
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
 * @see de.splatgames.parison.server.workspace.activity.web.v1.ActivityController
 * @see de.splatgames.parison.server.workspace.activity.web.v1.ProjectVisitController
 */
package de.splatgames.parison.server.workspace.activity.web.v1;
