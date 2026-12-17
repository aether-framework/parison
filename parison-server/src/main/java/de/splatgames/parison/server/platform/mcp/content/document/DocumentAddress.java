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

package de.splatgames.parison.server.platform.mcp.content.document;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The address of a document's resource: the document as JSON, one of its export formats, or one file a format writes.
 *
 * <ul>
 *   <li>{@code parison://projects/{project}/documents/{document}}: the content as JSON;</li>
 *   <li>{@code parison://projects/{project}/documents/{document}/formats/{format}}: the document in one of its type's
 *       export formats; a format that writes one file reads as that file, one that writes several as a list of
 *       them;</li>
 *   <li>{@code parison://projects/{project}/documents/{document}/formats/{format}/{file}}: one file of such a format,
 *       its path percent-encoded segment by segment.</li>
 * </ul>
 * Project and document are ids. An address in any other shape, with upper-case hex digits in an id or with a
 * percent-encoding that is not UTF-8, is no document address: {@link #parse(String)} returns empty, so every
 * malformed address reads as a missing resource.
 *
 * @param project  the project's id
 * @param document the document's id
 * @param format   the format's name, or {@code null} for the JSON content
 * @param file     the path of one file of the format, or {@code null} for the whole format
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DocumentAddress(@NotNull UUID project,
                              @NotNull UUID document,
                              @Nullable String format,
                              @Nullable String file) {

    /**
     * The address template of a document's JSON content.
     */
    @NotNull
    public static final String JSON_TEMPLATE = "parison://projects/{project}/documents/{document}";

    /**
     * The address template of a document in one of its export formats.
     */
    @NotNull
    public static final String FORMAT_TEMPLATE = "parison://projects/{project}/documents/{document}/formats/{format}";

    /**
     * The shape of every document address.
     */
    @NotNull
    private static final Pattern FORM = Pattern.compile("parison://projects/([0-9a-f-]{36})/documents/([0-9a-f-]{36})"
            + "(?:/formats/([a-z0-9][a-z0-9-]*)(?:/([^?#]+))?)?");

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code project} or {@code document} is {@code null}
     * @throws IllegalArgumentException if a file is named without a format, or a name is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentAddress {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(document, "document");
        if (file != null && (format == null || file.isBlank())) {
            throw new IllegalArgumentException("A file is named only within a format");
        }
        if (format != null && format.isBlank()) {
            throw new IllegalArgumentException("A format has a name");
        }
    }

    /**
     * Returns the address of a document's JSON content.
     *
     * @param project  the project's id
     * @param document the document's id
     * @return the address
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static DocumentAddress json(@NotNull final UUID project, @NotNull final UUID document) {
        return new DocumentAddress(project, document, null, null);
    }

    /**
     * Reads an address.
     *
     * @param uri the address as a client sent it
     * @return the address, or empty if the text is no document address
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    @NotNull
    public static Optional<DocumentAddress> parse(@NotNull final String uri) {
        final Matcher matcher = FORM.matcher(Objects.requireNonNull(uri, "uri"));
        if (!matcher.matches()) {
            return Optional.empty();
        }
        final Optional<UUID> project = id(matcher.group(1));
        final Optional<UUID> document = id(matcher.group(2));
        if (project.isEmpty() || document.isEmpty()) {
            return Optional.empty();
        }
        final String file = matcher.group(4);
        if (file == null) {
            return Optional.of(new DocumentAddress(project.get(), document.get(), matcher.group(3), null));
        }
        final StringBuilder decoded = new StringBuilder();
        for (final String segment : file.split("/", -1)) {
            final Optional<String> plain = decode(segment);
            if (plain.isEmpty() || plain.get().isEmpty() || plain.get().contains("/")) {
                return Optional.empty();
            }
            decoded.append(decoded.isEmpty() ? "" : "/").append(plain.get());
        }
        return Optional.of(new DocumentAddress(project.get(), document.get(), matcher.group(3), decoded.toString()));
    }

    /**
     * Returns the address as text.
     *
     * @return the address
     */
    @NotNull
    public String uri() {
        final StringBuilder uri = new StringBuilder("parison://projects/").append(this.project).append("/documents/")
                .append(this.document);
        if (this.format != null) {
            uri.append("/formats/").append(this.format);
        }
        if (this.file != null) {
            for (final String segment : this.file.split("/", -1)) {
                uri.append('/').append(encode(segment));
            }
        }
        return uri.toString();
    }

    /**
     * Returns the address as a URI.
     *
     * @return the URI
     */
    @NotNull
    public URI toUri() {
        return URI.create(this.uri());
    }

    /**
     * Returns the address of one file of this address's format.
     *
     * @param path the file's path inside the format's files
     * @return the address
     * @throws IllegalStateException if this address names no format
     * @throws NullPointerException  if {@code path} is {@code null}
     */
    @NotNull
    public DocumentAddress file(@NotNull final String path) {
        if (this.format == null) {
            throw new IllegalStateException("Only a format's address names its files");
        }
        return new DocumentAddress(this.project, this.document, this.format, Objects.requireNonNull(path, "path"));
    }

    /**
     * Returns the address of the document in a format.
     *
     * @param name the format's name
     * @return the address
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public DocumentAddress inFormat(@NotNull final String name) {
        return new DocumentAddress(this.project, this.document, Objects.requireNonNull(name, "name"), null);
    }

    /**
     * Reads an id written in the canonical lower-case form.
     *
     * @param text the text
     * @return the id, or empty if the text is no canonical id
     */
    @NotNull
    private static Optional<UUID> id(@NotNull final String text) {
        try {
            final UUID id = UUID.fromString(text);
            return id.toString().equals(text) ? Optional.of(id) : Optional.empty();
        } catch (final IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    /**
     * Percent-encodes a path segment: every byte outside the unreserved characters of RFC 3986.
     *
     * @param segment the segment
     * @return the encoded segment
     */
    @NotNull
    static String encode(@NotNull final String segment) {
        final StringBuilder encoded = new StringBuilder();
        for (final byte value : segment.getBytes(StandardCharsets.UTF_8)) {
            final char character = (char) (value & 0xFF);
            if ((character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z')
                    || (character >= '0' && character <= '9') || character == '-' || character == '.'
                    || character == '_' || character == '~') {
                encoded.append(character);
            } else {
                encoded.append('%').append(String.format(Locale.ROOT, "%02X", value & 0xFF));
            }
        }
        return encoded.toString();
    }

    /**
     * Decodes a percent-encoded path segment.
     *
     * @param segment the segment
     * @return the decoded text, or empty if an escape is malformed or the bytes are no UTF-8
     */
    @NotNull
    static Optional<String> decode(@NotNull final String segment) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int index = 0; index < segment.length(); index++) {
            final char character = segment.charAt(index);
            if (character == '%') {
                if (index + 2 >= segment.length()) {
                    return Optional.empty();
                }
                final int high = Character.digit(segment.charAt(index + 1), 16);
                final int low = Character.digit(segment.charAt(index + 2), 16);
                if (high < 0 || low < 0) {
                    return Optional.empty();
                }
                bytes.write(high * 16 + low);
                index += 2;
            } else if (character < 0x80) {
                bytes.write(character);
            } else {
                return Optional.empty();
            }
        }
        try {
            return Optional.of(StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes.toByteArray()))
                    .toString());
        } catch (final CharacterCodingException malformed) {
            return Optional.empty();
        }
    }
}
