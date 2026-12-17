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
 * The permission services: {@link de.splatgames.parison.server.workspace.project.permission.service.PermissionService}
 * computes effective access from the stored roles, rules, folders, connections and policies,
 * {@link de.splatgames.parison.server.workspace.project.permission.service.RuleService} reads and changes the rules,
 * and {@link de.splatgames.parison.server.workspace.project.permission.service.ActingAgent} tells the role and folder
 * chokepoints when the current request is an agent's.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.workspace.project.permission.service;
