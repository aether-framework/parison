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

package de.splatgames.parison.server.platform.modules.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.modules.dev.ModuleDevUi;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.session.SessionRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Announces rebuilt development UIs at {@code GET /dev/modules/events}, so the shell can remount a module's views as
 * soon as its author saves.
 *
 * <p>The endpoint is a server-sent event stream. Every event's data is a JSON object with the module id and the new
 * stamp, {@code {"id":"acme.quests","stamp":"dev-1764150000000"}}; the stamp is the version segment of the
 * module's UI URLs from then on. A new subscriber first receives the current stamp of every module served from a
 * folder. Outside development mode the endpoint answers {@code 404}.
 *
 * <p>The path lies below {@code /dev/} rather than {@code /api/v1/}: the stream belongs to the module author's dev
 * loop, not to the API that clients build on, and exists only in development mode. The shell reserves {@code /dev/}
 * as it does {@code /modules/}, so a missing path there is a {@code 404} and never the shell's entry page.
 *
 * <p>A browser session owns its subscriptions, at most {@value ModuleDevUi#MAX_SUBSCRIPTIONS_PER_OWNER} at a time,
 * and they end at the next heartbeat after the session logged out or expired. Requests with an API token are owned by
 * their user and end when the subscription times out.
 *
 * <p>The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleDevUi
 */
@Tag(name = "Module development", description = "Serving module UIs from local folders while developing them.")
@RestController
public class ModuleDevEventsController {

    /**
     * The UIs served from development folders.
     */
    @NotNull
    private final ModuleDevUi devUi;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Finds the stored sessions, to end the subscriptions of a session that is gone.
     */
    @NotNull
    private final ObjectProvider<SessionRepository<?>> sessions;

    /**
     * Creates the controller.
     *
     * @param devUi       the UIs served from development folders
     * @param currentUser returns the account of the current request
     * @param sessions    finds the stored sessions; without a session store a session's subscriptions end only when
     *                    they time out
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleDevEventsController(@NotNull final ModuleDevUi devUi,
                                     @NotNull final CurrentUser currentUser,
                                     @NotNull final ObjectProvider<SessionRepository<?>> sessions) {
        this.devUi = Objects.requireNonNull(devUi, "devUi");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
    }

    /**
     * Opens the stream of rebuilt development UIs.
     *
     * @param request the request, whose session owns the subscription
     * @return the event stream
     */
    @NotNull
    @Operation(summary = "Streams the rebuilds of development UIs", description = "Opens a server-sent event "
            + "stream that announces every successful rebuild of a module UI served from a local folder in "
            + "development mode. Each event's data is {\"id\":\"<module id>\",\"stamp\":\"dev-<millis>\"}: the "
            + "module's UI now lives under /modules/<id>/<stamp>/, and the shell remounts the module's views from "
            + "the new URLs. A new subscriber first receives the current stamp of every such module. Development "
            + "mode needs the Spring profile dev and parison.dev-mode=true; without it, or without any module "
            + "served from a folder, the endpoint answers 404. Every 20 seconds the stream carries a comment line. "
            + "The server ends a stream after 30 minutes, and a session's streams soon after it logged out or "
            + "expired; an EventSource reconnects by itself and receives the current stamps again. A session may "
            + "hold 16 streams and the server 256; beyond that the endpoint answers 429.")
    @ApiResponse(responseCode = "200", description = "The event stream; it stays open until the server ends it.")
    @ApiResponse(responseCode = "401", description = "The request is not authenticated.")
    @ApiResponse(responseCode = "404", description = "Development mode is off or serves no module.")
    @ApiResponse(responseCode = "429", description = "The session or the server has as many open streams as "
            + "allowed.")
    @GetMapping(path = "/dev/modules/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@NotNull final HttpServletRequest request) {
        final HttpSession session = this.currentUser.viaApiToken() ? null : request.getSession(false);
        if (session == null) {
            return this.devUi.subscribe("user " + this.currentUser.require().username(), () -> true);
        }
        final String id = session.getId();
        final SessionRepository<?> store = this.sessions.getIfAvailable();
        final BooleanSupplier alive = store == null ? () -> true : () -> store.findById(id) != null;
        return this.devUi.subscribe("session " + id, alive);
    }
}
