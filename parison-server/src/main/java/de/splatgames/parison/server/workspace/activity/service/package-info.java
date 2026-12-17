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
 * Records document activity and answers questions about it.
 *
 * <p>{@link de.splatgames.parison.server.workspace.activity.service.ActivityRecorder} writes,
 * {@link de.splatgames.parison.server.workspace.activity.service.ActivityService} and
 * {@link de.splatgames.parison.server.workspace.activity.service.DailyActivity} read.
 * {@link de.splatgames.parison.server.workspace.activity.service.ProjectVisits} keeps when users visit projects and
 * counts what others changed since. {@link de.splatgames.parison.server.workspace.activity.service.ChangeKind} names
 * the kinds of change and {@link de.splatgames.parison.server.workspace.activity.service.ActivityGroup} the ways the
 * daily counts can be grouped.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.workspace.activity.service.ActivityRecorder
 * @see de.splatgames.parison.server.workspace.activity.service.ActivityService
 */
package de.splatgames.parison.server.workspace.activity.service;
