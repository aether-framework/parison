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

package de.splatgames.parison.map.tiled.json;

import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.form.JsonMember;
import de.splatgames.parison.map.api.form.JsonValue;
import de.splatgames.parison.map.tiled.TiledException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * JSON as Tiled writes its world and project files, through Qt: members in the order given, four spaces per level,
 * {@code "name": value}, numbers as written, and a line break at the end.
 *
 * <p>The parser keeps what a world or project file says beyond its meaning: the order of members and the text of
 * numbers, in {@link JsonValue}. It accepts only JSON (RFC 8259), at most 256 levels deep, and refuses everything
 * else with a message naming the place.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class QtJson {

    /**
     * The deepest nesting the parser accepts; Tiled's own files nest fewer than ten levels.
     */
    private static final int MAX_DEPTH = 32;

    /**
     * The most bytes a file may take when it is written again: the 64 MiB a file of the project may have, so that
     * whatever is read can be exported. Qt indents every line by its depth, so deep nesting written out can grow far
     * beyond the file it was read from.
     */
    static final long MAX_WRITTEN = 64L * 1024 * 1024;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private QtJson() {
    }

    /**
     * A parsed file: its value and its layout.
     *
     * @param value the root value
     * @param file  the layout
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Parsed(@NotNull JsonValue value, @NotNull FileForm file) {
    }

    /**
     * Parses a file.
     *
     * @param text the file as text
     * @return the root value and the file's layout
     * @throws TiledException if the text is not JSON
     */
    @NotNull
    public static Parsed parse(@NotNull final String text) {
        final boolean bom = text.startsWith("﻿");
        final String body = bom ? text.substring(1) : text;
        final String newline = body.contains("\r\n") ? "\r\n" : "\n";
        final String unified = body.replace("\r\n", "\n");
        final Parser parser = new Parser(unified);
        parser.skipSpace();
        final JsonValue value = parser.value(0);
        final int end = parser.position;
        parser.skipSpace();
        if (parser.position != unified.length()) {
            throw new TiledException("JSON goes on after its value, at character " + parser.position);
        }
        final int indent = indentOf(unified);
        if (writtenSize(value, 0, indent) > MAX_WRITTEN) {
            throw new TiledException("The file would take more than " + MAX_WRITTEN + " bytes written again, more than "
                    + "a file of the project may have");
        }
        final String trailing = unified.substring(end);
        return new Parsed(value, new FileForm(newline, Optional.empty(), bom, "\n".equals(trailing),
                indent, trailing.isEmpty() || "\n".equals(trailing) ? Optional.empty()
                : Optional.of(trailing)));
    }

    /**
     * Writes a value as a file.
     *
     * @param value the root value
     * @param file  the layout
     * @return the file's bytes
     */
    @NotNull
    static byte[] write(@NotNull final JsonValue value, @NotNull final FileForm file) {
        final StringBuilder out = new StringBuilder(4096);
        writeValue(out, value, 0, file.indent());
        if (file.epilog().isPresent()) {
            out.append(file.epilog().get());
        } else if (file.finalNewline()) {
            out.append('\n');
        }
        String text = out.toString();
        if ("\r\n".equals(file.newline())) {
            text = text.replace("\n", "\r\n");
        }
        if (file.byteOrderMark()) {
            text = "﻿" + text;
        }
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Formats a number as Qt writes it: whole numbers without a fraction, others in their shortest form.
     *
     * @param value the number, finite
     * @return the text
     */
    @NotNull
    public static String number(final double value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e15) {
            return Long.toString((long) value);
        }
        return new BigDecimal(Double.toString(value)).stripTrailingZeros().toPlainString();
    }

    /**
     * Returns the bytes a value takes when written as Qt writes it, counting characters, without writing it.
     *
     * @param value  the value
     * @param level  its nesting level
     * @param indent the spaces per level
     * @return the size, at most a little more than {@link #MAX_WRITTEN} once it exceeds it
     */
    public static long writtenSize(@NotNull final JsonValue value, final int level, final int indent) {
        long size = 0;
        switch (value.kind()) {
            case "object" -> {
                size += 2 + (long) indent * level + 1;
                for (final JsonMember member : value.members()) {
                    size += (long) indent * (level + 1) + member.name().length() + 6
                            + writtenSize(member.value(), level + 1, indent);
                    if (size > MAX_WRITTEN) {
                        return size;
                    }
                }
            }
            case "array" -> {
                size += 2 + (long) indent * level + 1;
                for (final JsonValue item : value.items()) {
                    size += (long) indent * (level + 1) + 2 + writtenSize(item, level + 1, indent);
                    if (size > MAX_WRITTEN) {
                        return size;
                    }
                }
            }
            case "string" -> size += value.text().length() + 2L;
            default -> size += Math.max(4, value.text().length());
        }
        return size;
    }

    /**
     * Finds the indentation of a file: the spaces before its first indented line.
     *
     * @param text the file
     * @return the spaces, 4 if no line is indented
     */
    private static int indentOf(@NotNull final String text) {
        final int line = text.indexOf('\n');
        if (line < 0) {
            return 4;
        }
        int spaces = 0;
        while (line + 1 + spaces < text.length() && text.charAt(line + 1 + spaces) == ' ') {
            spaces++;
        }
        return spaces == 0 || spaces > 16 ? 4 : spaces;
    }

    /**
     * Writes one value.
     *
     * @param out    the text to append to
     * @param value  the value
     * @param level  the nesting level of the value
     * @param indent the spaces per level
     */
    private static void writeValue(@NotNull final StringBuilder out,
                                   @NotNull final JsonValue value,
                                   final int level,
                                   final int indent) {
        switch (value.kind()) {
            case "object" -> {
                out.append("{\n");
                final List<JsonMember> members = value.members();
                for (int index = 0; index < members.size(); index++) {
                    out.append(" ".repeat(indent * (level + 1))).append('"');
                    escape(out, members.get(index).name());
                    out.append("\": ");
                    writeValue(out, members.get(index).value(), level + 1, indent);
                    out.append(index < members.size() - 1 ? ",\n" : "\n");
                }
                out.append(" ".repeat(indent * level)).append('}');
            }
            case "array" -> {
                out.append("[\n");
                final List<JsonValue> items = value.items();
                for (int index = 0; index < items.size(); index++) {
                    out.append(" ".repeat(indent * (level + 1)));
                    writeValue(out, items.get(index), level + 1, indent);
                    out.append(index < items.size() - 1 ? ",\n" : "\n");
                }
                out.append(" ".repeat(indent * level)).append(']');
            }
            case "string" -> {
                out.append('"');
                escape(out, value.text());
                out.append('"');
            }
            case "null" -> out.append("null");
            default -> out.append(value.text());
        }
    }

    /**
     * Escapes a string as Qt does: quotes, backslashes and control characters.
     *
     * @param out  the text to append to
     * @param text the string
     */
    private static void escape(@NotNull final StringBuilder out, @NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            switch (character) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (character < 0x20) {
                        out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) character));
                    } else {
                        out.append(character);
                    }
                }
            }
        }
    }

    /**
     * A recursive-descent parser over one text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Parser {

        /**
         * The text.
         */
        @NotNull
        private final String text;

        /**
         * The position of the next character.
         */
        private int position;

        /**
         * Starts at the beginning of a text.
         *
         * @param text the text
         */
        private Parser(@NotNull final String text) {
            this.text = text;
        }

        /**
         * Skips white space.
         */
        private void skipSpace() {
            while (this.position < this.text.length()) {
                final char character = this.text.charAt(this.position);
                if (character != ' ' && character != '\n' && character != '\r' && character != '\t') {
                    return;
                }
                this.position++;
            }
        }

        /**
         * Reads one value.
         *
         * @param depth the nesting depth
         * @return the value
         * @throws TiledException if the text is not a value
         */
        @NotNull
        private JsonValue value(final int depth) {
            if (depth > MAX_DEPTH) {
                throw new TiledException("JSON is nested deeper than " + MAX_DEPTH + " levels");
            }
            if (this.position >= this.text.length()) {
                throw new TiledException("JSON ends where a value is expected");
            }
            final char character = this.text.charAt(this.position);
            return switch (character) {
                case '{' -> this.object(depth);
                case '[' -> this.array(depth);
                case '"' -> JsonValue.string(this.string());
                case 't' -> this.literal("true", JsonValue.bool(true));
                case 'f' -> this.literal("false", JsonValue.bool(false));
                case 'n' -> this.literal("null", new JsonValue("null", "", List.of(), List.of()));
                default -> JsonValue.number(this.number());
            };
        }

        /**
         * Reads an object.
         *
         * @param depth the nesting depth
         * @return the object
         */
        @NotNull
        private JsonValue object(final int depth) {
            this.position++;
            final List<JsonMember> members = new ArrayList<>();
            this.skipSpace();
            if (this.peek() == '}') {
                this.position++;
                return JsonValue.object(members);
            }
            while (true) {
                this.skipSpace();
                if (this.peek() != '"') {
                    throw this.problem("a member name");
                }
                final String name = this.string();
                this.skipSpace();
                if (this.peek() != ':') {
                    throw this.problem("a colon");
                }
                this.position++;
                this.skipSpace();
                members.add(new JsonMember(name, this.value(depth + 1)));
                this.skipSpace();
                final char next = this.peek();
                this.position++;
                if (next == '}') {
                    return JsonValue.object(members);
                }
                if (next != ',') {
                    this.position--;
                    throw this.problem("a comma or the end of an object");
                }
            }
        }

        /**
         * Reads an array.
         *
         * @param depth the nesting depth
         * @return the array
         */
        @NotNull
        private JsonValue array(final int depth) {
            this.position++;
            final List<JsonValue> items = new ArrayList<>();
            this.skipSpace();
            if (this.peek() == ']') {
                this.position++;
                return JsonValue.array(items);
            }
            while (true) {
                this.skipSpace();
                items.add(this.value(depth + 1));
                this.skipSpace();
                final char next = this.peek();
                this.position++;
                if (next == ']') {
                    return JsonValue.array(items);
                }
                if (next != ',') {
                    this.position--;
                    throw this.problem("a comma or the end of an array");
                }
            }
        }

        /**
         * Reads a string.
         *
         * @return the characters, unescaped
         */
        @NotNull
        private String string() {
            this.position++;
            final StringBuilder value = new StringBuilder();
            while (true) {
                if (this.position >= this.text.length()) {
                    throw new TiledException("JSON ends inside a string");
                }
                final char character = this.text.charAt(this.position++);
                if (character == '"') {
                    return value.toString();
                }
                if (character < 0x20) {
                    throw new TiledException("A JSON string holds a control character at " + (this.position - 1));
                }
                if (character != '\\') {
                    value.append(character);
                    continue;
                }
                if (this.position >= this.text.length()) {
                    throw new TiledException("JSON ends inside a string");
                }
                final char escaped = this.text.charAt(this.position++);
                switch (escaped) {
                    case '"', '\\', '/' -> value.append(escaped);
                    case 'b' -> value.append('\b');
                    case 'f' -> value.append('\f');
                    case 'n' -> value.append('\n');
                    case 'r' -> value.append('\r');
                    case 't' -> value.append('\t');
                    case 'u' -> {
                        final char unit = this.unit();
                        if (Character.isHighSurrogate(unit)) {
                            if (!this.text.startsWith("\\u", this.position)) {
                                throw this.problem("the second half of a surrogate pair");
                            }
                            this.position += 2;
                            final char low = this.unit();
                            if (!Character.isLowSurrogate(low)) {
                                throw this.problem("the second half of a surrogate pair");
                            }
                            value.append(unit).append(low);
                        } else if (Character.isLowSurrogate(unit)) {
                            throw this.problem("the first half of a surrogate pair");
                        } else {
                            value.append(unit);
                        }
                    }
                    default -> throw this.problem("an escape");
                }
            }
        }

        /**
         * Reads the four hexadecimal digits of a {@code \\u} escape.
         *
         * @return the UTF-16 unit they name
         * @throws TiledException if four hexadecimal digits do not follow
         */
        private char unit() {
            if (this.position + 4 > this.text.length()) {
                throw new TiledException("JSON ends inside an escape");
            }
            int unit = 0;
            for (int index = 0; index < 4; index++) {
                final int digit = Character.digit(this.text.charAt(this.position + index), 16);
                if (digit < 0 || this.text.charAt(this.position + index) > 'f') {
                    throw this.problem("four hexadecimal digits");
                }
                unit = unit * 16 + digit;
            }
            this.position += 4;
            return (char) unit;
        }

        /**
         * Reads a number, keeping its text.
         *
         * @return the text
         */
        @NotNull
        private String number() {
            final int start = this.position;
            if (this.peek() == '-') {
                this.position++;
            }
            final int digits = this.digits();
            if (digits == 0) {
                throw this.problem("a value");
            }
            if (this.peek() == '.') {
                this.position++;
                if (this.digits() == 0) {
                    throw this.problem("digits after the point");
                }
            }
            if (this.peek() == 'e' || this.peek() == 'E') {
                this.position++;
                if (this.peek() == '+' || this.peek() == '-') {
                    this.position++;
                }
                if (this.digits() == 0) {
                    throw this.problem("the digits of an exponent");
                }
            }
            return this.text.substring(start, this.position);
        }

        /**
         * Skips digits.
         *
         * @return how many
         */
        private int digits() {
            final int start = this.position;
            while (this.position < this.text.length() && Character.isDigit(this.text.charAt(this.position))
                    && this.text.charAt(this.position) < 0x80) {
                this.position++;
            }
            return this.position - start;
        }

        /**
         * Reads a literal.
         *
         * @param word  the literal's text
         * @param value its value
         * @return the value
         */
        @NotNull
        private JsonValue literal(@NotNull final String word, @NotNull final JsonValue value) {
            if (!this.text.startsWith(word, this.position)) {
                throw this.problem("a value");
            }
            this.position += word.length();
            return value;
        }

        /**
         * Returns the next character without moving.
         *
         * @return the character, or 0 at the end
         */
        private char peek() {
            return this.position < this.text.length() ? this.text.charAt(this.position) : 0;
        }

        /**
         * Returns the failure of an expectation at the current position.
         *
         * @param expected what was expected
         * @return the exception to throw
         */
        @NotNull
        private TiledException problem(@NotNull final String expected) {
            return new TiledException("JSON has no " + expected + " at character " + this.position);
        }
    }
}
