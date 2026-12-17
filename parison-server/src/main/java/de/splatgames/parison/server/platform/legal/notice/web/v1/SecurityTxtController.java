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
package de.splatgames.parison.server.platform.legal.notice.web.v1;

import de.splatgames.parison.server.platform.legal.notice.service.LegalNotices;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves the machine-readable security contact (RFC 9116) at {@value LegalNotices#SECURITY_TXT_PATH}.
 *
 * <p>The file names Parison's publisher as the contact for vulnerabilities in Parison itself. Its expiry date is
 * computed at every request, so it never runs out on a server that keeps running.
 *
 * <p>The controller is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LegalNotices#securityTxt(java.time.Instant)
 */
@Tag(name = "Legal notices")
@RestController
public class SecurityTxtController {

    /**
     * The media type of the file, as RFC 9116 asks.
     */
    static final String MEDIA_TYPE = "text/plain;charset=UTF-8";

    /**
     * The legal notices.
     */
    @NotNull
    private final LegalNotices notices;

    /**
     * The clock the expiry date is computed from.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the controller.
     *
     * @param notices the legal notices
     * @param clock   the server clock
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecurityTxtController(@NotNull final LegalNotices notices, @NotNull final Clock clock) {
        this.notices = Objects.requireNonNull(notices, "notices");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the security contact file.
     *
     * @return the file's text
     */
    @NotNull
    @Operation(
            summary = "Returns the machine-readable security contact",
            description = "Returns security.txt as RFC 9116 describes it: the address vulnerabilities in Parison "
                    + "itself are reported to, the preferred languages and an expiry date half a year ahead. Needs "
                    + "no authentication.")
    @ApiResponse(responseCode = "200", description = "The security.txt file.")
    @GetMapping(path = LegalNotices.SECURITY_TXT_PATH, produces = MEDIA_TYPE)
    public String securityTxt() {
        return this.notices.securityTxt(this.clock.instant());
    }
}
