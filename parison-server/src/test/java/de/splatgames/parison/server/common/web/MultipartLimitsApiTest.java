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

package de.splatgames.parison.server.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.files.TemporaryFiles;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Holds multipart bodies to the general limit everywhere except the import endpoints, and lets only signed-in people
 * send the large ones there, through the real servlet container, so nothing is spooled to disk for a refused body.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class MultipartLimitsApiTest {

    /**
     * How long a request may take.
     */
    @NotNull
    private static final Duration TIMEOUT = Patience.of(Duration.ofSeconds(30));

    /**
     * A multipart body a little above the general limit of 16 MiB.
     */
    @NotNull
    private static final byte[] LARGE = new byte[(16 << 20) + 1024];

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Where the servlet container spools multipart parts.
     */
    @Autowired
    private TemporaryFiles temporary;

    @Test
    @DisplayName("a multipart body above 16 MiB is refused with 413 at any endpoint but the imports, before any part "
            + "is spooled")
    void holdsMultipartElsewhereToTheGeneralLimit() throws IOException {
        final Answer sized = this.send("/api/v1/projects", true);

        assertThat(sized.statusCode()).isEqualTo(413);
        assertThat(this.spooled()).isEmpty();
    }

    @Test
    @DisplayName("a multipart body without a length is refused with 411 outside the imports")
    void refusesUnsizedMultipartElsewhere() throws IOException {
        final Answer unsized = this.send("/somewhere", false);

        assertThat(unsized.statusCode()).isEqualTo(411);
        assertThat(unsized.body()).contains("must announce its length");
        assertThat(this.spooled()).isEmpty();
    }

    @Test
    @DisplayName("an import of files from somebody who is not signed in is refused with 401 before its parts are read")
    void refusesAnonymousImports() throws IOException {
        final Answer preview = this.send("/api/v1/projects/import-files/preview", true);
        final Answer unsized = this.send("/api/v1/projects/import-files", false);

        assertThat(preview.statusCode()).isEqualTo(401);
        assertThat(unsized.statusCode()).isEqualTo(401);
        assertThat(this.spooled()).isEmpty();
    }

    /**
     * Sends the head of a large multipart request without signing in, and reads the final answer without sending
     * any of the body; the servlet container's go-ahead ({@code 100 Continue}) is skipped.
     *
     * @param path  the path
     * @param sized {@code true} to announce the length, {@code false} to announce chunks
     * @return the answer: its status and what follows the status line
     * @throws IOException if the exchange fails
     */
    @NotNull
    private Answer send(@NotNull final String path, final boolean sized) throws IOException {
        try (Socket socket = new Socket("localhost", this.port)) {
            socket.setSoTimeout((int) TIMEOUT.toMillis());
            final String head = "POST " + path + " HTTP/1.1\r\nHost: localhost\r\n"
                    + "Content-Type: multipart/form-data; boundary=b\r\nAccept: application/problem+json\r\n"
                    + "Expect: 100-continue\r\n"
                    + (sized ? "Content-Length: " + LARGE.length : "Transfer-Encoding: chunked") + "\r\n\r\n";
            final OutputStream output = socket.getOutputStream();
            output.write(head.getBytes(StandardCharsets.US_ASCII));
            output.flush();
            final BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(),
                    StandardCharsets.UTF_8));
            String status = Objects.requireNonNull(input.readLine(), "no answer");
            while (status.startsWith("HTTP/1.1 100")) {
                Objects.requireNonNull(input.readLine(), "no blank line after the go-ahead");
                status = Objects.requireNonNull(input.readLine(), "no answer after the go-ahead");
            }
            final StringBuilder rest = new StringBuilder();
            final char[] buffer = new char[4096];
            int read = input.read(buffer);
            while (read >= 0) {
                rest.append(buffer, 0, read);
                read = input.read(buffer);
            }
            return new Answer(Integer.parseInt(status.substring(9, 12)), rest.toString());
        }
    }

    /**
     * An answer of the server.
     *
     * @param statusCode the status
     * @param body       what follows the status line, headers included
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Answer(int statusCode, @NotNull String body) {
    }

    /**
     * Lists what the servlet container spooled.
     *
     * @return the spooled files
     * @throws IOException if the directory cannot be listed
     */
    @NotNull
    private List<Path> spooled() throws IOException {
        try (Stream<Path> files = Files.list(this.temporary.multipartDirectory())) {
            return files.toList();
        }
    }
}
