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
 * The people of the server: adding a person with an invitation, passing on their links, removing them from the
 * studio in one step, deleting accounts, and project memberships with a last day.
 *
 * <p>Accounts themselves belong to the account feature; this package works on them for the administrators, who
 * answer "who is in, who should not be?", and for the owners of projects, who answer "who works on this project
 * until when?".
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.workspace.people.service.People
 * @see de.splatgames.parison.server.workspace.people.service.AccessEnds
 */
package de.splatgames.parison.server.workspace.people.service;
