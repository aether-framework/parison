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

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.AccountRules;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Service;

/**
 * Sends email through the email server of the server settings.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The email server is read from {@link ServerSettings#email()} for every email, so a change in the settings
 *       takes effect with the next email, without a restart.</li>
 *   <li>{@link #send} sends at once and reports a failure as an {@link ApiException}: 409 without an email server,
 *       502 when the email server cannot be reached or refuses. {@link #later} runs work, typically a send, on a
 *       background thread and only logs a failure; it is for emails the person asking must not wait for or learn
 *       about, such as a reset link requested on the sign-in page.</li>
 *   <li>Connecting, reading and writing each give up after {@value #TIMEOUT_MILLIS} milliseconds.</li>
 *   <li>Neither addresses nor bodies are logged; a body may hold a one-time link.</li>
 * </ul>
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MailTexts
 */
@Service
public class Mailer implements DisposableBean {

    /**
     * How long connecting to, reading from and writing to the email server may each take, in milliseconds.
     */
    public static final int TIMEOUT_MILLIS = 10_000;

    /**
     * The most background tasks that run at once.
     */
    public static final int MAX_RUNNING = 16;

    /**
     * Logs failures of background work, without addresses or bodies.
     */
    private static final Logger LOG = LoggerFactory.getLogger(Mailer.class);

    /**
     * Reads the email server.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Runs {@link #later} work, one virtual thread per task.
     */
    @NotNull
    private final ExecutorService background = Executors.newVirtualThreadPerTaskExecutor();

    /**
     * Holds the number of {@link #later} tasks that run at once to {@link #MAX_RUNNING}; work beyond it is dropped,
     * so a flood of requests cannot pile up threads and connections to the email server.
     */
    @NotNull
    private final Semaphore running = new Semaphore(MAX_RUNNING);

    /**
     * Creates the service.
     *
     * @param settings reads the email server
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    public Mailer(@NotNull final ServerSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Tells whether an email server is set up.
     *
     * @return {@code true} if emails can be sent
     */
    public boolean available() {
        return this.settings.email().isPresent();
    }

    /**
     * Tells whether emails can carry links: an email server is set up and the server knows its public address, so a
     * link in an email is complete.
     *
     * @return {@code true} if invitation and reset links can be emailed
     */
    public boolean linksPossible() {
        return this.available() && this.settings.publicUrl().isPresent();
    }

    /**
     * Sends an email now.
     *
     * @param message the email
     * @throws ApiException         with status 409 if no email server is set up, 502 if the email server cannot be
     *                              reached or refuses the email
     * @throws NullPointerException if {@code message} is {@code null}
     */
    public void send(@NotNull final MailMessage message) {
        Objects.requireNonNull(message, "message");
        final ServerSettings.EmailServer server = this.settings.email().orElseThrow(() -> ApiException.conflict(
                "No email server is set up; set one up in the server settings, or pass the link on yourself"));
        final SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(server.from());
        mail.setTo(message.to());
        mail.setSubject(message.subject());
        mail.setText(message.text());
        try {
            sender(server, this.settings.emailPassword().orElse(null)).send(mail);
        } catch (final MailException exception) {
            throw ApiException.badGateway("The email server " + server.host() + ":" + server.port() + " did not take "
                    + "the email: " + reason(exception) + ". Check the email server settings.");
        }
    }

    /**
     * Sends a test email to an administrator, so they know the email server settings work.
     *
     * @param actor the administrator
     * @param to    the address to send to, or {@code null} or blank for the administrator's own
     * @return the address the email went to
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 422 if there is no address to
     *                      send to, 409 if no email server is set up, 502 if the email server refuses
     */
    @NotNull
    public String sendTest(@NotNull final UserEntity actor, @Nullable final String to) {
        if (!actor.active() || !actor.administrator()) {
            throw ApiException.forbidden("Only administrators test the email server");
        }
        final String address = Optional.ofNullable(AccountRules.email(to)).or(() -> Optional.ofNullable(actor.email()))
                .orElseThrow(() -> ApiException.invalid("Give an address to send the test email to; your account has "
                        + "none"));
        this.send(MailTexts.test(address, actor.displayName(), this.settings.publicUrl().map(Object::toString)
                .orElse(null)));
        return address;
    }

    /**
     * Runs work on a background thread, logging a failure instead of reporting it.
     *
     * <p>At most {@value #MAX_RUNNING} tasks run at once; a task beyond that is dropped and logged.
     *
     * @param work the work, typically one that ends in {@link #send}
     * @throws NullPointerException if {@code work} is {@code null}
     */
    public void later(@NotNull final Runnable work) {
        Objects.requireNonNull(work, "work");
        if (!this.running.tryAcquire()) {
            LOG.warn("An email was dropped: {} emails are on their way already", MAX_RUNNING);
            return;
        }
        this.background.execute(() -> {
            try {
                work.run();
            } catch (final RuntimeException exception) {
                LOG.warn("An email could not be sent: {}", exception.getMessage());
            } finally {
                this.running.release();
            }
        });
    }

    /**
     * Waits for background work to finish when the server stops.
     */
    @Override
    public void destroy() {
        this.background.close();
    }

    /**
     * Builds a sender for one email.
     *
     * <p>{@code TLS} speaks SMTP over TLS from the first byte ({@code smtps}); {@code STARTTLS} requires the upgrade
     * and refuses a server that does not offer it, so a password never travels in clear text; {@code NONE} sends
     * without protection, for a relay on the same host.
     *
     * @param server   the email server
     * @param password its password, or {@code null} without login
     * @return the sender
     */
    @NotNull
    private static JavaMailSenderImpl sender(@NotNull final ServerSettings.EmailServer server,
                                             @Nullable final String password) {
        final JavaMailSenderImpl sender = new JavaMailSenderImpl();
        final boolean tls = server.security() == ServerSettings.EmailSecurity.TLS;
        final String protocol = tls ? "smtps" : "smtp";
        sender.setProtocol(protocol);
        sender.setHost(server.host());
        sender.setPort(server.port());
        sender.setDefaultEncoding(StandardCharsets.UTF_8.name());
        final Properties properties = new Properties();
        final String prefix = "mail." + protocol + ".";
        properties.setProperty(prefix + "connectiontimeout", Integer.toString(TIMEOUT_MILLIS));
        properties.setProperty(prefix + "timeout", Integer.toString(TIMEOUT_MILLIS));
        properties.setProperty(prefix + "writetimeout", Integer.toString(TIMEOUT_MILLIS));
        if (server.security() == ServerSettings.EmailSecurity.STARTTLS) {
            properties.setProperty(prefix + "starttls.enable", "true");
            properties.setProperty(prefix + "starttls.required", "true");
        }
        if (tls || server.security() == ServerSettings.EmailSecurity.STARTTLS) {
            properties.setProperty(prefix + "ssl.checkserveridentity", "true");
        }
        if (server.username() != null) {
            properties.setProperty(prefix + "auth", "true");
            sender.setUsername(server.username());
            sender.setPassword(password);
        }
        sender.setJavaMailProperties(properties);
        return sender;
    }

    /**
     * Returns the innermost message of a failure, which names what the email server said.
     *
     * @param exception the failure
     * @return the message, shortened to 200 characters
     */
    @NotNull
    private static String reason(@NotNull final Throwable exception) {
        final Throwable inner = exception.getCause();
        if (inner != null) {
            return reason(inner);
        }
        final String message = exception.getMessage() == null ? exception.getClass().getSimpleName()
                : exception.getMessage();
        final String line = message.strip().replace('\r', ' ').replace('\n', ' ');
        return line.length() > 200 ? line.substring(0, 200) + "..." : line;
    }
}
