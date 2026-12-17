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

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.context.AuthorizationServerContextHolder;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends the answers of the authorization endpoint back to the client with the issuer, as RFC 9207 asks.
 *
 * <p>Every redirect to the client, the code as well as an error, carries {@code iss} with the authorization server's
 * issuer besides {@code state}. A client that talks to more than one authorization server checks it and so cannot be
 * tricked into sending a code from this server to another one (a mix-up attack). The metadata announces this with
 * {@code authorization_response_iss_parameter_supported}.
 *
 * <h2>Handing the answer to the consent page</h2>
 * A browser that follows a redirect after posting a form checks the redirect against the page's
 * {@code form-action} policy, which admits only this server: a code sent back to another origin that way never
 * arrives. The consent page therefore posts the person's answer with a script and the header
 * {@value #HAND_BACK_HEADER}{@code : }{@value #HAND_BACK_JSON}; such a request is answered with {@code 200} and
 * {@code {"location": "..."}}, the very address the redirect would have named, and the page navigates there itself.
 * Nothing else changes: the same checks run, the code is issued once and only for the person's own session, and it
 * is neither logged nor cached ({@code Cache-Control: no-store}). The header is not one a page of another origin
 * may send without a preflight, which this server never grants, so only this server's own pages can read the
 * address.
 *
 * <p>An error whose request has no redirect address that may be trusted (an unknown client, a redirect address the
 * client did not register or that the allowlist no longer admits) is answered with {@code 400} here and never sent
 * anywhere.
 *
 * <p>The handlers are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IssuerResponses implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

    /**
     * The request header that asks for the answer as JSON instead of a redirect.
     */
    @NotNull
    public static final String HAND_BACK_HEADER = "X-Parison-Hand-Back";

    /**
     * The value of {@link #HAND_BACK_HEADER} that asks for the answer as JSON.
     */
    @NotNull
    public static final String HAND_BACK_JSON = "json";

    /**
     * Writes the JSON answer.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Sends the redirects.
     */
    @NotNull
    private final RedirectStrategy redirects = new DefaultRedirectStrategy();

    /**
     * Creates the handlers.
     */
    public IssuerResponses() {
        // No state beyond the redirect strategy.
    }

    /**
     * Sends the code back to the client, with the client's state and the issuer.
     *
     * @param request        the request
     * @param response       the response
     * @param authentication the authorization code request, with its code
     * @throws IOException if the redirect cannot be sent
     */
    @Override
    public void onAuthenticationSuccess(@NotNull final HttpServletRequest request,
                                        @NotNull final HttpServletResponse response,
                                        @NotNull final Authentication authentication) throws IOException {
        final OAuth2AuthorizationCodeRequestAuthenticationToken result =
                (OAuth2AuthorizationCodeRequestAuthenticationToken) authentication;
        final OAuth2AuthorizationCode code = Objects.requireNonNull(result.getAuthorizationCode(), "code");
        final UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(Objects.requireNonNull(
                result.getRedirectUri(), "redirect")).queryParam(OAuth2ParameterNames.CODE, code.getTokenValue());
        this.send(request, response, uri, result.getState());
    }

    /**
     * Sends an error back to the client with the client's state and the issuer, or answers {@code 400} when there is
     * no redirect address to trust.
     *
     * @param request   the request
     * @param response  the response
     * @param exception the error
     * @throws IOException if the answer cannot be sent
     */
    @Override
    public void onAuthenticationFailure(@NotNull final HttpServletRequest request,
                                        @NotNull final HttpServletResponse response,
                                        @NotNull final AuthenticationException exception) throws IOException {
        final OAuth2AuthorizationCodeRequestAuthenticationException failed =
                exception instanceof final OAuth2AuthorizationCodeRequestAuthenticationException codeRequest
                        ? codeRequest : null;
        final OAuth2Error error = failed == null ? new OAuth2Error("server_error") : failed.getError();
        final OAuth2AuthorizationCodeRequestAuthenticationToken failedRequest = failed == null ? null
                : failed.getAuthorizationCodeRequestAuthentication();
        final String redirect = failedRequest == null ? null : failedRequest.getRedirectUri();
        if (redirect == null || redirect.isBlank()) {
            response.sendError(HttpStatus.BAD_REQUEST.value(), error.toString());
            return;
        }
        final UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(redirect)
                .queryParam(OAuth2ParameterNames.ERROR, error.getErrorCode());
        if (error.getDescription() != null && !error.getDescription().isBlank()) {
            uri.queryParam(OAuth2ParameterNames.ERROR_DESCRIPTION, encode(error.getDescription()));
        }
        if (error.getUri() != null && !error.getUri().isBlank()) {
            uri.queryParam(OAuth2ParameterNames.ERROR_URI, encode(error.getUri()));
        }
        this.send(request, response, uri, failedRequest.getState());
    }

    /**
     * Adds state and issuer and sends the redirect, or the address as JSON when the consent page asked for it.
     *
     * @param request  the request
     * @param response the response
     * @param uri      the redirect so far, its components encoded
     * @param state    the client's state, or {@code null}
     * @throws IOException if the redirect cannot be sent
     */
    private void send(@NotNull final HttpServletRequest request,
                      @NotNull final HttpServletResponse response,
                      @NotNull final UriComponentsBuilder uri,
                      @Nullable final String state) throws IOException {
        if (state != null && !state.isBlank()) {
            uri.queryParam(OAuth2ParameterNames.STATE, encode(state));
        }
        uri.queryParam("iss", encode(AuthorizationServerContextHolder.getContext().getIssuer()));
        final String location = uri.build(true).toUriString();
        if (HAND_BACK_JSON.equals(request.getHeader(HAND_BACK_HEADER))) {
            response.setStatus(HttpStatus.OK.value());
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8);
            response.getOutputStream().write(JSON.writeValueAsBytes(Map.of("location", location)));
            return;
        }
        this.redirects.sendRedirect(request, response, location);
    }

    /**
     * Encodes a query value.
     *
     * @param value the value
     * @return the encoded value
     */
    @NotNull
    private static String encode(@NotNull final String value) {
        return UriUtils.encode(value, StandardCharsets.UTF_8);
    }
}
