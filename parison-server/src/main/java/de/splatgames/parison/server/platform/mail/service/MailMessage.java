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

package de.splatgames.parison.server.platform.mail.service;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * An email to send: one recipient, a subject and a plain-text body.
 *
 * <p>The body of an invitation or reset email holds a one-time link, so {@link #toString()} never shows it.
 *
 * @param to      the recipient's address
 * @param subject the subject line
 * @param text    the body, plain text with {@code \n} line ends
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Mailer
 */
public record MailMessage(@NotNull String to, @NotNull String subject, @NotNull String text) {

    /**
     * Checks the parts.
     *
     * @throws NullPointerException if a part is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MailMessage {
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(text, "text");
    }

    /**
     * Returns the subject only; the recipient and the body stay out of logs.
     *
     * @return a short description
     */
    @NotNull
    @Override
    public String toString() {
        return "MailMessage[" + this.subject + "]";
    }
}
