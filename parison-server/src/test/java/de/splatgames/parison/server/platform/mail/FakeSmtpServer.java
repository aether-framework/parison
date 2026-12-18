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

package de.splatgames.parison.server.platform.mail;

import de.splatgames.parison.module.api.testing.Patience;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An SMTP server for tests: it accepts every email on a free local port and keeps it to read, or refuses every
 * recipient when told to.
 *
 * <p>It speaks only what a client needs to hand over an email without login or TLS: {@code EHLO}, {@code HELO},
 * {@code MAIL}, {@code RCPT}, {@code DATA}, {@code RSET}, {@code NOOP} and {@code QUIT}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FakeSmtpServer implements AutoCloseable {

    /**
     * How long a held email waits for {@link #release()} at most, so a test that forgets it cannot hang.
     */
    private static final Duration HOLD_LIMIT = Patience.of(Duration.ofSeconds(10));

    /**
     * The socket clients connect to.
     */
    @NotNull
    private final ServerSocket socket;

    /**
     * The emails received.
     */
    @NotNull
    private final BlockingQueue<Received> received = new LinkedBlockingQueue<>();

    /**
     * Whether every recipient is refused.
     */
    private volatile boolean refusing;

    /**
     * While set, the server keeps each email and holds back its answer until the latch is opened.
     */
    @Nullable
    private volatile CountDownLatch holding;

    /**
     * Starts the server on a free port of the loopback address.
     */
    public FakeSmtpServer() {
        try {
            this.socket = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        Thread.ofVirtual().start(this::accept);
    }

    /**
     * Returns the port.
     *
     * @return the port the server listens on
     */
    public int port() {
        return this.socket.getLocalPort();
    }

    /**
     * Makes the server refuse every recipient from now on, or accept them again.
     *
     * @param refuse whether to refuse
     */
    public void refuse(final boolean refuse) {
        this.refusing = refuse;
    }

    /**
     * Holds back the answer to every email from now on, so the sender waits inside its send until
     * {@link #release()}; the email itself can already be read.
     */
    public void hold() {
        this.holding = new CountDownLatch(1);
    }

    /**
     * Answers the held emails and stops holding.
     */
    public void release() {
        final CountDownLatch latch = this.holding;
        this.holding = null;
        if (latch != null) {
            latch.countDown();
        }
    }

    /**
     * Waits for the next email.
     *
     * @param timeout how long to wait at most
     * @return the email
     * @throws AssertionError if none arrives in time
     */
    @NotNull
    public Received next(@NotNull final Duration timeout) {
        try {
            final Received email = this.received.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (email == null) {
                throw new AssertionError("No email arrived within " + timeout);
            }
            return email;
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for an email", exception);
        }
    }

    /**
     * Returns the next email if one has arrived already.
     *
     * @return the email, or {@code null}
     */
    @Nullable
    public Received poll() {
        return this.received.poll();
    }

    /**
     * Stops the server.
     */
    @Override
    public void close() {
        try {
            this.socket.close();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Accepts connections until the server is closed.
     */
    private void accept() {
        while (!this.socket.isClosed()) {
            try {
                final Socket client = this.socket.accept();
                Thread.ofVirtual().start(() -> this.serve(client));
            } catch (final IOException closed) {
                return;
            }
        }
    }

    /**
     * Speaks SMTP with one client.
     *
     * @param client the connection
     */
    private void serve(@NotNull final Socket client) {
        try (client; BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream(),
                StandardCharsets.ISO_8859_1)); OutputStream out = client.getOutputStream()) {
            client.setSoTimeout(10_000);
            reply(out, "220 fake ESMTP");
            final List<String> recipients = new ArrayList<>();
            String line;
            while ((line = in.readLine()) != null) {
                final String command = line.length() < 4 ? line.toUpperCase(Locale.ROOT)
                        : line.substring(0, 4).toUpperCase(Locale.ROOT);
                switch (command) {
                    case "EHLO" -> reply(out, "250 fake");
                    case "HELO", "MAIL", "RSET", "NOOP" -> reply(out, "250 OK");
                    case "RCPT" -> {
                        if (this.refusing) {
                            reply(out, "550 No such mailbox here");
                        } else {
                            recipients.add(line.substring(line.indexOf('<') + 1, line.lastIndexOf('>')));
                            reply(out, "250 OK");
                        }
                    }
                    case "DATA" -> {
                        reply(out, "354 Go ahead");
                        final StringBuilder data = new StringBuilder();
                        String body;
                        while ((body = in.readLine()) != null && !body.equals(".")) {
                            data.append(body.startsWith("..") ? body.substring(1) : body).append("\r\n");
                        }
                        this.received.add(new Received(List.copyOf(recipients), data.toString()));
                        recipients.clear();
                        final CountDownLatch latch = this.holding;
                        if (latch != null) {
                            try {
                                latch.await(HOLD_LIMIT.toMillis(), TimeUnit.MILLISECONDS);
                            } catch (final InterruptedException exception) {
                                Thread.currentThread().interrupt();
                                return;
                            }
                        }
                        reply(out, "250 Queued");
                    }
                    case "QUIT" -> {
                        reply(out, "221 Bye");
                        return;
                    }
                    default -> reply(out, "502 Not implemented");
                }
            }
        } catch (final IOException ended) {
            // The client went away; nothing to keep.
        }
    }

    /**
     * Sends one reply line.
     *
     * @param out  the connection
     * @param line the reply without its line end
     * @throws IOException if the client is gone
     */
    private static void reply(@NotNull final OutputStream out, @NotNull final String line) throws IOException {
        out.write((line + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    /**
     * An email the server received.
     *
     * @param recipients the addresses it was sent to
     * @param data       the message as sent, headers and body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Received(@NotNull List<String> recipients, @NotNull String data) {

        /**
         * Returns the decoded subject.
         *
         * @return the subject
         */
        @NotNull
        public String subject() {
            try {
                return this.message().getSubject();
            } catch (final MessagingException exception) {
                throw new AssertionError(exception);
            }
        }

        /**
         * Returns the decoded plain-text body.
         *
         * @return the body
         */
        @NotNull
        public String text() {
            try {
                return String.valueOf(this.message().getContent()).replace("\r\n", "\n");
            } catch (final MessagingException | IOException exception) {
                throw new AssertionError(exception);
            }
        }

        /**
         * Parses the message.
         *
         * @return the message
         * @throws MessagingException if it is no message
         */
        @NotNull
        private MimeMessage message() throws MessagingException {
            return new MimeMessage(Session.getInstance(new Properties()),
                    new ByteArrayInputStream(this.data.getBytes(StandardCharsets.ISO_8859_1)));
        }
    }
}
