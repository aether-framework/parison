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
 * What a person or an agent may do in a project, per module and per module-defined scope, on top of the project role
 * and the folder rules.
 *
 * <h2>Rules</h2>
 * A project's owners and administrators set two kinds of rule on an {@link
 * de.splatgames.parison.server.workspace.project.permission.AccessWay access way}, a direct membership or a team's
 * assignment to the project:
 * <ul>
 *   <li>a {@link de.splatgames.parison.server.workspace.project.permission.ModuleRule module rule} narrows what the
 *       way's role allows in one module to {@code NONE}, {@code READ} or {@code CHANGE};</li>
 *   <li>a {@link de.splatgames.parison.server.workspace.project.permission.ScopeRule scope rule} narrows the changes
 *       the way allows in one module to the listed values of one of the module's scopes, such as "only the language
 *       {@code ja}".</li>
 * </ul>
 *
 * <h2>Semantics</h2>
 * <ul>
 *   <li>Owners and administrators of the project, and server administrators, are exempt from module and scope rules,
 *       as they are from folder rules.</li>
 *   <li>For everyone else, the access to a module is the highest, over the person's ways into the project, of the
 *       way's role read as module access ({@code VIEWER} and {@code COMMENTER} read, the others change), narrowed by
 *       the way's module rule. A rule on one way never narrows another: a team's narrowed role leaves a direct
 *       membership as it is, and the reverse. A module the project turned off is read only for everyone.</li>
 *   <li>Scope rules narrow only changes ({@code ADD}, {@code CHANGE}, {@code DELETE}), never reads. A change is
 *       allowed when a single way changes the module and allows every value it touches; a scope rule that lists no
 *       value leaves its way only reading the module; a change that touches a scope as a whole passes only a way with
 *       no rule on that scope.</li>
 *   <li>Commenting needs a way whose role comments and whose module rule leaves the module readable.</li>
 *   <li>Folder rules apply on top of module and scope rules.</li>
 *   <li>For an agent, the connection's grant and the project's agent policy narrow the result further: the agent acts
 *       only in projects its grant reaches while its connection is live, its person active and agents switched on
 *       for the installation and the project; only with the actions both grant and policy allow (reading among them),
 *       in the modules, types, folders and documents the grant names, within the grant's scope values; and never with
 *       a role above {@code EDITOR}. Whether an allowed edit waits as a suggestion is decided by the connection's mode
 *       and the policy's loosest mode together, so the policy only ever adds suggestions.</li>
 *   <li>No rule ever widens: an effective access is never wider than the role alone, and an agent's never wider than
 *       its person's. Adding a rule never widens anything; removing one never narrows anything.</li>
 * </ul>
 * A project without rules behaves exactly as with roles and folder rules alone.
 *
 * <h2>One question for every write</h2>
 * Every path that writes a module's document (whole saves, part operations, live operations, restores, imports,
 * comments, patches, accepted suggestions) asks one
 * {@link de.splatgames.parison.server.workspace.project.permission.EffectiveAccess} for the actor who writes, from
 * {@link de.splatgames.parison.server.workspace.project.permission.Permissions}. No answer is cached under a key that
 * leaves out the connection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.workspace.project.permission;
