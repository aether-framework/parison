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

package de.splatgames.parison.server.common.security;

import de.splatgames.parison.server.common.web.ProblemType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers requests Spring Security refuses with RFC 9457 problem documents, like every other refusal of the API.
 *
 * <p>A request without login gets {@code 401} with the detail {@value #LOGIN_DETAIL}; a request without a valid CSRF
 * token or without the needed role gets {@code 403}. The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProblemResponses implements AuthenticationEntryPoint, AccessDeniedHandler {

    /**
     * The detail of a {@code 401} answer.
     */
    static final String LOGIN_DETAIL = "Log in first, or send a personal API token as Authorization: Bearer";

    /**
     * Writes the problem documents.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Creates the handler.
     */
    ProblemResponses() {
    }

    /**
     * Answers a request without login.
     *
     * @param request   the request
     * @param response  the response to write
     * @param exception why the request is not authenticated
     * @throws IOException if the response cannot be written
     */
    @Override
    public void commence(@NotNull final HttpServletRequest request,
                         @NotNull final HttpServletResponse response,
                         @NotNull final AuthenticationException exception) throws IOException {
        write(request, response, HttpStatus.UNAUTHORIZED, LOGIN_DETAIL);
    }

    /**
     * Answers a request that is logged in but not allowed, or lacks a valid CSRF token.
     *
     * @param request   the request
     * @param response  the response to write
     * @param exception why access is denied
     * @throws IOException if the response cannot be written
     */
    @Override
    public void handle(@NotNull final HttpServletRequest request,
                       @NotNull final HttpServletResponse response,
                       @NotNull final AccessDeniedException exception) throws IOException {
        write(request, response, HttpStatus.FORBIDDEN, "The request is not allowed; changing requests from a browser "
                + "need the X-XSRF-TOKEN header with the value of the XSRF-TOKEN cookie");
    }

    /**
     * Writes a problem document without a type of its own.
     *
     * @param request  the request
     * @param response the response
     * @param status   the status, whose reason is the title
     * @param detail   the detail sentence
     * @throws IOException if the response cannot be written
     */
    static void write(@NotNull final HttpServletRequest request,
                      @NotNull final HttpServletResponse response,
                      @NotNull final HttpStatus status,
                      @NotNull final String detail) throws IOException {
        write(request, response, status, "about:blank", status.getReasonPhrase(), detail);
    }

    /**
     * Writes a problem document of a type clients tell apart.
     *
     * @param request  the request
     * @param response the response
     * @param status   the status
     * @param type     the type, which also gives the title
     * @param detail   the detail sentence
     * @throws IOException if the response cannot be written
     */
    static void write(@NotNull final HttpServletRequest request,
                      @NotNull final HttpServletResponse response,
                      @NotNull final HttpStatus status,
                      @NotNull final ProblemType type,
                      @NotNull final String detail) throws IOException {
        write(request, response, status, type.uri().toString(), type.title(), detail);
    }

    /**
     * Writes a problem document as UTF-8 JSON, with the same fields and content type as the problem documents of
     * the controllers: {@code type}, {@code title}, {@code status}, {@code detail} and {@code instance}, the path of
     * the request.
     *
     * @param request  the request
     * @param response the response
     * @param status   the status
     * @param type     the type URI
     * @param title    the title
     * @param detail   the detail sentence
     * @throws IOException if the response cannot be written
     */
    private static void write(@NotNull final HttpServletRequest request,
                              @NotNull final HttpServletResponse response,
                              @NotNull final HttpStatus status,
                              @NotNull final String type,
                              @NotNull final String title,
                              @NotNull final String detail) throws IOException {
        final Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", type);
        problem.put("title", title);
        problem.put("status", status.value());
        problem.put("detail", detail);
        problem.put("instance", request.getRequestURI());
        response.setStatus(status.value());
        response.setContentType("application/problem+json");
        response.getOutputStream().write(MAPPER.writeValueAsBytes(problem));
    }
}
