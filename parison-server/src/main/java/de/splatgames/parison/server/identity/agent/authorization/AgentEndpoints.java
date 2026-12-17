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

package de.splatgames.parison.server.identity.agent.authorization;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The addresses, scopes and token prefixes of signing agents in, in one place.
 *
 * <p>The agents' endpoint and the sign-in live on the server's own origin: the endpoint at {@value #MCP}, its
 * metadata (RFC 9728) at {@value #RESOURCE_METADATA}{@value #MCP}, the authorization server's metadata (RFC 8414) at
 * {@code /.well-known/oauth-authorization-server}, and its endpoints below {@code /oauth2/}. The consent page and
 * the login are routes of the shell.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentEndpoints {

    /**
     * The path of the agents' endpoint, which is also the resource every agent token is bound to.
     */
    @NotNull
    public static final String MCP = "/mcp";

    /**
     * The path the metadata of a protected resource lives below; the agents' endpoint's is this path followed by
     * {@value #MCP}.
     */
    @NotNull
    public static final String RESOURCE_METADATA = "/.well-known/oauth-protected-resource";

    /**
     * The path of the authorization server's metadata.
     */
    @NotNull
    public static final String SERVER_METADATA = "/.well-known/oauth-authorization-server";

    /**
     * The path of the authorization endpoint, where the consent form is posted as well.
     */
    @NotNull
    public static final String AUTHORIZE = "/oauth2/authorize";

    /**
     * The path of the token endpoint.
     */
    @NotNull
    public static final String TOKEN = "/oauth2/token";

    /**
     * The path clients register themselves at.
     */
    @NotNull
    public static final String REGISTER = "/oauth2/register";

    /**
     * The path of the token introspection endpoint, which is closed: the agents' endpoint checks tokens in the same
     * process.
     */
    @NotNull
    public static final String INTROSPECT = "/oauth2/introspect";

    /**
     * The shell's route of the consent page.
     */
    @NotNull
    public static final String CONSENT_PAGE = "/connect";

    /**
     * The shell's route of the login.
     */
    @NotNull
    public static final String LOGIN_PAGE = "/login";

    /**
     * The scope of reading.
     */
    @NotNull
    public static final String READ_SCOPE = "parison:read";

    /**
     * The scope of changing.
     */
    @NotNull
    public static final String WRITE_SCOPE = "parison:write";

    /**
     * Every scope a client may ask for, in the order the metadata lists them.
     */
    @NotNull
    @Unmodifiable
    public static final List<String> SCOPES = List.of(READ_SCOPE, WRITE_SCOPE);

    /**
     * The prefix every agent credential starts with, and that no other credential of the server has.
     */
    @NotNull
    public static final String PREFIX = "mcp_";

    /**
     * The prefix of access tokens.
     */
    @NotNull
    public static final String ACCESS_TOKEN_PREFIX = PREFIX + "at_";

    /**
     * The prefix of refresh tokens.
     */
    @NotNull
    public static final String REFRESH_TOKEN_PREFIX = PREFIX + "rt_";

    /**
     * The prefix of connection keys.
     */
    @NotNull
    public static final String KEY_PREFIX = PREFIX + "key_";

    /**
     * The name under which an authorization keeps the id of the connection the person consented to.
     */
    @NotNull
    public static final String CONNECTION_ATTRIBUTE = "parison.agent.connection";

    /**
     * The longest agent sign-in a login returns to.
     */
    public static final int LONGEST_SIGN_IN_RETURN = 4096;

    /**
     * Prevents instantiation; the class only has constants and one check.
     */
    private AgentEndpoints() {
    }

    /**
     * Tells whether a path is an agent's sign-in that a login may return to: the authorization endpoint with a
     * query, on this server.
     *
     * <p>Only that endpoint qualifies, so a crafted link to a login can send a signed-in browser nowhere else; the
     * endpoint checks the request's parameters again when the browser arrives.
     *
     * @param path the path with its query
     * @return {@code true} if it starts with {@value #AUTHORIZE}{@code ?}, has at most
     *         {@value #LONGEST_SIGN_IN_RETURN} characters and no white space, control character or backslash
     */
    public static boolean isSignInReturn(@NotNull final String path) {
        if (!path.startsWith(AUTHORIZE + "?") || path.length() > LONGEST_SIGN_IN_RETURN) {
            return false;
        }
        return path.chars().noneMatch(c -> c <= ' ' || c == '\\' || c == 0x7f);
    }
}
