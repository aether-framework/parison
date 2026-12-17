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

package de.splatgames.parison.module.api.format.text;

import de.splatgames.aether.datafixers.api.result.DataResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Writes and reads comma-separated tables as RFC 4180 describes them, for formats that export a document as CSV.
 *
 * <p>A table is a list of rows, a row a list of fields. The class only knows text: what the rows mean, which row is a
 * header and how many fields a row needs is up to the format.
 *
 * <h2>Writing</h2>
 * Fields are separated by commas and rows end with CR LF, including the last row. A field is enclosed in double
 * quotes when it contains a comma, a double quote, a CR, an LF or a byte order mark (which reading would otherwise
 * skip at the start of the text), and double quotes inside it are doubled; every other field is written as it is.
 * An empty table is the empty text.
 *
 * <h2>Reading</h2>
 * Reading accepts what writing produces and the usual variations of spreadsheet tools:
 * <ul>
 *   <li>rows may end with CR LF, LF or CR, and the last row may end without a line break;</li>
 *   <li>a leading byte order mark (U+FEFF) is skipped;</li>
 *   <li>quoted fields may contain commas, doubled quotes and line breaks of any kind, which are kept as they are;</li>
 *   <li>an empty line is a row with one empty field.</li>
 * </ul>
 * A quote inside an unquoted field, text after the closing quote of a field, and a quoted field that never ends are
 * errors; the message names the line and column, counted from 1. Reading never throws for malformed text.
 *
 * <h2>Spreadsheet formulas</h2>
 * Fields are written unchanged, so a field that starts with {@code =}, {@code +}, {@code -} or {@code @} is a formula
 * when the file is opened in a spreadsheet tool. Escaping it would change the data, so the class leaves the decision
 * to the reader of the file.
 *
 * <h2>Cost</h2>
 * Writing and reading are linear in the length of the text and never recurse. The class is stateless and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CsvTable {

    /**
     * The line break written after every row.
     */
    public static final String LINE_BREAK = "\r\n";

    /**
     * The byte order mark skipped at the start of a text.
     */
    private static final char BYTE_ORDER_MARK = '﻿';

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private CsvTable() {
    }

    /**
     * Writes rows as CSV text.
     *
     * @param rows the rows; every row needs at least one field
     * @return the CSV text
     * @throws NullPointerException if {@code rows}, a row or a field is {@code null}
     * @throws IllegalArgumentException if a row has no fields
     */
    @NotNull
    public static String write(@NotNull final List<? extends List<String>> rows) {
        Objects.requireNonNull(rows, "rows");
        final StringBuilder text = new StringBuilder();
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            final List<String> row = Objects.requireNonNull(rows.get(rowIndex), "row");
            if (row.isEmpty()) {
                throw new IllegalArgumentException("Row " + (rowIndex + 1) + " has no fields");
            }
            for (int fieldIndex = 0; fieldIndex < row.size(); fieldIndex++) {
                if (fieldIndex > 0) {
                    text.append(',');
                }
                appendField(text, Objects.requireNonNull(row.get(fieldIndex), "field"));
            }
            text.append(LINE_BREAK);
        }
        return text.toString();
    }

    /**
     * Reads CSV text into rows.
     *
     * @param text the CSV text
     * @return the rows, unmodifiable, or an error naming the line and column of the first problem
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static DataResult<@Unmodifiable List<List<String>>> parse(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        final StringBuilder field = new StringBuilder();
        int index = !text.isEmpty() && text.charAt(0) == BYTE_ORDER_MARK ? 1 : 0;
        int line = 1;
        int lineStart = index;
        boolean quoted = false;
        boolean afterQuote = false;
        boolean fieldStarted = false;
        int quoteLine = 0;
        int quoteColumn = 0;
        while (index < text.length()) {
            final char character = text.charAt(index);
            if (quoted) {
                if (character == '"') {
                    if (index + 1 < text.length() && text.charAt(index + 1) == '"') {
                        field.append('"');
                        index += 2;
                        continue;
                    }
                    quoted = false;
                    afterQuote = true;
                } else {
                    field.append(character);
                    if (character == '\n' || (character == '\r' && !(index + 1 < text.length()
                            && text.charAt(index + 1) == '\n'))) {
                        line++;
                        lineStart = index + 1;
                    }
                }
                index++;
                continue;
            }
            if (character == ',') {
                row.add(field.toString());
                field.setLength(0);
                afterQuote = false;
                fieldStarted = true;
                index++;
            } else if (character == '\r' || character == '\n') {
                row.add(field.toString());
                field.setLength(0);
                rows.add(List.copyOf(row));
                row = new ArrayList<>();
                afterQuote = false;
                fieldStarted = false;
                index += character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n' ? 2 : 1;
                line++;
                lineStart = index;
            } else if (afterQuote) {
                return DataResult.error("Line " + line + ", column " + (index - lineStart + 1)
                        + ": text after the closing quote of a field");
            } else if (character == '"') {
                if (field.length() > 0) {
                    return DataResult.error("Line " + line + ", column " + (index - lineStart + 1)
                            + ": a quote inside an unquoted field; enclose the field in quotes and double the quote");
                }
                quoted = true;
                fieldStarted = true;
                quoteLine = line;
                quoteColumn = index - lineStart + 1;
                index++;
            } else {
                field.append(character);
                fieldStarted = true;
                index++;
            }
        }
        if (quoted) {
            return DataResult.error("Line " + quoteLine + ", column " + quoteColumn
                    + ": the quoted field starting here never ends");
        }
        if (fieldStarted || afterQuote || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(List.copyOf(row));
        }
        return DataResult.success(List.copyOf(rows));
    }

    /**
     * Appends one field, quoted if it needs to be.
     *
     * @param text  the text to append to
     * @param field the field
     */
    private static void appendField(@NotNull final StringBuilder text, @NotNull final String field) {
        boolean needsQuotes = false;
        for (int index = 0; index < field.length() && !needsQuotes; index++) {
            final char character = field.charAt(index);
            needsQuotes = character == ',' || character == '"' || character == '\r' || character == '\n'
                    || character == BYTE_ORDER_MARK;
        }
        if (!needsQuotes) {
            text.append(field);
            return;
        }
        text.append('"');
        for (int index = 0; index < field.length(); index++) {
            final char character = field.charAt(index);
            if (character == '"') {
                text.append('"');
            }
            text.append(character);
        }
        text.append('"');
    }
}
