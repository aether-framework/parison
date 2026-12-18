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

package de.splatgames.parison.server.testing;

import de.splatgames.parison.module.api.testing.Patience;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends one HTTP/1.1 request to the server under test as a reverse proxy on the same machine forwards it: over
 * {@code localhost}, with the {@code Host} header of the public address the person typed.
 *
 * <p>The JDK's HTTP client refuses to set {@code Host}, so this writes the request on a plain socket, asks the server
 * to close the connection after the answer, and reads the answer with a bounded wait.
 *
 * @param status  the status code
 * @param headers the answer's headers, names in lower case, the first value of each
 * @param body    the body, decoded as UTF-8
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProxiedRequest(int status, @NotNull Map<String, String> headers, @NotNull String body) {

    /**
     * How long connecting and every read may take.
     */
    private static final int TIMEOUT_MILLIS = Math.toIntExact(Patience.seconds(10) * 1_000);

    /**
     * Reads bodies as JSON.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Sends a request without a body.
     *
     * @param port    the port the server listens on
     * @param method  the method
     * @param path    the path with its query
     * @param host    the value of the {@code Host} header, such as {@code parison.example.com}
     * @param headers more headers
     * @return the answer
     * @throws UncheckedIOException if the exchange fails or times out
     */
    @NotNull
    public static ProxiedRequest send(final int port,
                                      @NotNull final String method,
                                      @NotNull final String path,
                                      @NotNull final String host,
                                      @NotNull final Map<String, String> headers) {
        return send(port, method, path, host, headers, null);
    }

    /**
     * Sends a request.
     *
     * @param port    the port the server listens on
     * @param method  the method
     * @param path    the path with its query
     * @param host    the value of the {@code Host} header, such as {@code parison.example.com}
     * @param headers more headers
     * @param body    the body, or {@code null} for none
     * @return the answer
     * @throws UncheckedIOException if the exchange fails or times out
     */
    @NotNull
    public static ProxiedRequest send(final int port,
                                      @NotNull final String method,
                                      @NotNull final String path,
                                      @NotNull final String host,
                                      @NotNull final Map<String, String> headers,
                                      @Nullable final String body) {
        final byte[] content = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        final StringBuilder head = new StringBuilder(method).append(' ').append(path).append(" HTTP/1.1\r\n")
                .append("Host: ").append(host).append("\r\n").append("Connection: close\r\n");
        headers.forEach((name, value) -> head.append(name).append(": ").append(value).append("\r\n"));
        if (body != null) {
            head.append("Content-Length: ").append(content.length).append("\r\n");
        }
        head.append("\r\n");
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", port), TIMEOUT_MILLIS);
            socket.setSoTimeout(TIMEOUT_MILLIS);
            final OutputStream out = socket.getOutputStream();
            out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
            out.write(content);
            out.flush();
            return parse(socket.getInputStream().readAllBytes());
        } catch (final IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    /**
     * Returns one header.
     *
     * @param name the name, in any case
     * @return its first value, or empty
     */
    @NotNull
    public Optional<String> header(@NotNull final String name) {
        return Optional.ofNullable(this.headers.get(name.toLowerCase(Locale.ROOT)));
    }

    /**
     * Reads the body as JSON.
     *
     * @return the tree
     */
    @NotNull
    public JsonNode tree() {
        return MAPPER.readTree(this.body);
    }

    /**
     * Parses a whole answer.
     *
     * @param raw the bytes the server sent before it closed the connection
     * @return the answer
     * @throws IOException if the answer is malformed
     */
    @NotNull
    private static ProxiedRequest parse(@NotNull final byte[] raw) throws IOException {
        final String text = new String(raw, StandardCharsets.ISO_8859_1);
        final int end = text.indexOf("\r\n\r\n");
        if (end < 0) {
            throw new IOException("The answer has no end of its head: " + text);
        }
        final List<String> lines = text.substring(0, end).lines().toList();
        final String statusLine = lines.getFirst();
        final int afterVersion = statusLine.indexOf(' ');
        final int status = Integer.parseInt(statusLine.substring(afterVersion + 1, afterVersion + 4));
        final Map<String, String> headers = new LinkedHashMap<>();
        for (final String line : lines.subList(1, lines.size())) {
            final int colon = line.indexOf(':');
            if (colon > 0) {
                headers.putIfAbsent(line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
                        line.substring(colon + 1).trim());
            }
        }
        byte[] body = Arrays.copyOfRange(raw, end + 4, raw.length);
        if ("chunked".equalsIgnoreCase(headers.get("transfer-encoding"))) {
            body = unchunk(body);
        }
        return new ProxiedRequest(status, headers, new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Decodes a chunked body.
     *
     * @param chunked the body as sent
     * @return the body's bytes
     * @throws IOException if a chunk is malformed
     */
    @NotNull
    private static byte[] unchunk(@NotNull final byte[] chunked) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final InputStream in = new ByteArrayInputStream(chunked);
        while (true) {
            final StringBuilder size = new StringBuilder();
            int read;
            while ((read = in.read()) != -1 && read != '\n') {
                if (read != '\r') {
                    size.append((char) read);
                }
            }
            final int extension = size.indexOf(";");
            final String bare = (extension < 0 ? size.toString() : size.substring(0, extension)).trim();
            if (bare.isEmpty()) {
                throw new IOException("A chunk has no size");
            }
            final int length = Integer.parseInt(bare, 16);
            if (length == 0) {
                return out.toByteArray();
            }
            out.write(in.readNBytes(length));
            if (in.read() != '\r' || in.read() != '\n') {
                throw new IOException("A chunk does not end with CRLF");
            }
        }
    }
}
