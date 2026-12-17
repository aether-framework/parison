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

package de.splatgames.parison.server.platform.mail.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request and response bodies of the email test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MailViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private MailViews() {
    }

    /**
     * Asks for a test email.
     *
     * @param to the address to send it to, or {@code null} for the administrator's own
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SendTestEmail", description = "Sends a test email through the stored email server.")
    public record SendTest(
            @Schema(description = "The address to send it to; absent: the administrator's own.",
                    example = "erik@example.com", nullable = true) @Nullable String to) {
    }

    /**
     * Where a test email went.
     *
     * @param to the address
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TestEmailSent", description = "The email server took the test email.")
    public record Sent(@Schema(description = "The address it was sent to.", example = "erik@example.com")
                       @NotNull String to) {
    }
}
