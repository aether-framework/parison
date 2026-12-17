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
 * Version 1 of the API of the legal notices, below {@code /api/v1/legal}: the notices of the third-party software
 * Parison ships, its license texts and notice texts by key, Parison's own notices and its security contact; and
 * {@code /.well-known/security.txt}, the security contact in the form RFC 9116 defines, which has no version in its
 * path.
 *
 * <p>Every endpoint is readable without signing in: the notices and the security contact must reach anyone who can
 * reach the server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.legal.notice.web.v1.LegalNoticesController
 * @see de.splatgames.parison.server.platform.legal.notice.web.v1.SecurityTxtController
 */
package de.splatgames.parison.server.platform.legal.notice.web.v1;
