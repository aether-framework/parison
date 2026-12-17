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
 * Module actions: typed server code of a module that the module's own browser code runs for the person in front of
 * it.
 *
 * <p>{@link de.splatgames.parison.server.platform.modules.action.ActionRunner} runs an action and every action it runs
 * in turn as one unit, stored under the person by the person's own rights, all or nothing;
 * {@code web.v1} serves it at {@code POST /api/v1/projects/{projectId}/modules/{module}/actions/{name}} and {@code dto}
 * holds the bodies.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>An action never does more than the person may: every edit is checked against the person's effective access,
 *       and against the module that produced it, which may change only its own documents.</li>
 *   <li>An action may run actions of its own module and of the modules it depends on, at most
 *       {@link de.splatgames.parison.module.api.action.Actions#MAX_DEPTH} deep; their edits join the unit.</li>
 *   <li>A failure of module code is contained: it is logged against the module, the person sees a sentence, and
 *       nothing changes.</li>
 *   <li>An action that changes nothing opens no write transaction.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.platform.modules.action;
