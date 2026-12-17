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

package de.splatgames.parison.server.identity.securitylog.service;

/**
 * Through what a security log entry happened.
 *
 * <p>The names are stored and sent by the API; they never change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SecurityEvents
 */
public enum SecurityEventVia {

    /**
     * A request from a browser, signed in with a session or not signed in at all.
     */
    BROWSER,

    /**
     * A request authenticated with a personal API token.
     */
    API_TOKEN,

    /**
     * A request of an agent client: a call to the agents' endpoint with an agent's token or connection key, a token or
     * a sign-in asked for at the agents' authorization endpoints, or one of those refused.
     *
     * @since 0.1.0
     */
    AGENT,

    /**
     * A command run on the host, such as {@code admin reset-link}, outside the interface.
     */
    HOST,

    /**
     * The server itself, outside any request, for example a scheduled job.
     */
    SERVER
}
