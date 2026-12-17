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
 * The REST controllers of the people of the server, version 1 of the API.
 *
 * <p>Administrators work at {@code /api/v1/people}; the last day of a membership is set at
 * {@code /api/v1/projects/{projectId}/members/{username}/access}, and {@code /api/v1/me/access-ending} tells who
 * should know which memberships end soon. The bodies are in {@code people.dto}; the controllers import nothing from
 * the persistence layer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.workspace.people.web.v1.PeopleController
 * @see de.splatgames.parison.server.workspace.people.web.v1.AccessController
 */
package de.splatgames.parison.server.workspace.people.web.v1;
