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
 * The REST controllers of accounts, sessions, the setup and the personal API tokens, version 1 of the API.
 *
 * <p>A fresh server has no users and offers a one-time setup at {@code /api/v1/setup}; whoever completes it becomes the
 * first administrator. Afterwards administrators create accounts at {@code /api/v1/users} and pass on invitation and
 * reset links, which the person opens at {@code /api/v1/links}. Browsers log in at
 * {@code /api/v1/session} and keep a session cookie; tools use personal API tokens from {@code /api/v1/me/tokens}. The
 * bodies are in {@code account.dto}, the rules in {@code account.service} and the stored accounts and tokens in
 * {@code account.persistence}.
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
 * @see de.splatgames.parison.server.identity.account.web.v1.SessionController
 * @see de.splatgames.parison.server.identity.account.web.v1.UserController
 */
package de.splatgames.parison.server.identity.account.web.v1;
