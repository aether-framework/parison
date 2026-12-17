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

package de.splatgames.parison.module.api.template;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One reason a folder template cannot be used, with where it is in the file.
 *
 * <p>A problem names its place three ways: the {@link #line()} and {@link #column()} an editor jumps to, the
 * {@link #path()} into the template's structure as a JSON Pointer such as {@code /folders/0/name}, and the
 * {@link #excerpt()}, the text of that line. {@link #message()} says in one English sentence what is wrong and what
 * to write instead; {@link #kind()} and {@link #arguments()} carry the same in a form an interface translates.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Line and column count from 1. The column counts code points, as YAML parsers and editors do. A problem of
 *       the file as a whole, such as one that is too large, is at line 1, column 1.</li>
 *   <li>The path is empty for the file as a whole and for a problem before the structure is known, such as a syntax
 *       error.</li>
 *   <li>The excerpt is the line without its line break, cut to {@value #MAX_EXCERPT} characters; it is empty when the
 *       line is empty or the problem has no line of its own.</li>
 *   <li>The arguments are sorted by name. Their names and meanings are listed on each {@link Kind}.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param line      the line, from 1
 * @param column    the column in code points, from 1
 * @param path      the place in the structure as a JSON Pointer, or the empty string
 * @param kind      what kind of problem it is
 * @param arguments the details the message names, by argument name; copied and sorted
 * @param message   the problem in one English sentence
 * @param excerpt   the text of the line, cut to {@value #MAX_EXCERPT} characters
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderTemplate#read(String)
 */
public record TemplateProblem(int line,
                              int column,
                              @NotNull String path,
                              @NotNull Kind kind,
                              @NotNull @Unmodifiable Map<String, String> arguments,
                              @NotNull String message,
                              @NotNull String excerpt) {

    /**
     * The most characters of a line an excerpt keeps.
     */
    public static final int MAX_EXCERPT = 160;

    /**
     * Validates the components and copies the arguments.
     *
     * @throws NullPointerException if a reference component, an argument name or an argument value is {@code null}
     * @throws IllegalArgumentException if the line or the column is below 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TemplateProblem {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(excerpt, "excerpt");
        if (line < 1 || column < 1) {
            throw new IllegalArgumentException("Line and column count from 1; they are " + line + " and " + column);
        }
        final TreeMap<String, String> sorted = new TreeMap<>();
        Objects.requireNonNull(arguments, "arguments").forEach((name, value) -> sorted.put(
                Objects.requireNonNull(name, "argument name"), Objects.requireNonNull(value, "argument value")));
        arguments = Collections.unmodifiableMap(sorted);
        excerpt = excerpt.length() > MAX_EXCERPT ? excerpt.substring(0, MAX_EXCERPT) : excerpt;
    }

    /**
     * Returns the problem as a compiler would print it: the line and column, the message, and the excerpt with a mark
     * below the column.
     *
     * @return the problem on two or three lines
     */
    @NotNull
    public String describe() {
        final StringBuilder text = new StringBuilder().append("line ").append(this.line).append(", column ")
                .append(this.column).append(": ").append(this.message);
        if (!this.excerpt.isEmpty()) {
            text.append("\n    ").append(this.excerpt);
            final int offset = Math.min(this.column - 1, this.excerpt.codePointCount(0, this.excerpt.length()));
            text.append("\n    ").append(" ".repeat(offset)).append('^');
        }
        return text.toString();
    }

    /**
     * What kind of problem a template has.
     *
     * <p>Each kind lists the {@linkplain TemplateProblem#arguments() arguments} it carries. The {@link #code()} of a
     * kind is stable and is what the server returns, so a client can translate the problem.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * The text is not valid YAML. Argument {@code detail}: the parser's own English description.
         */
        SYNTAX,

        /**
         * The file is not UTF-8.
         */
        ENCODING,

        /**
         * The file is larger than {@value FolderTemplate#MAX_BYTES} bytes. Arguments {@code bytes} and {@code max}.
         */
        TOO_LARGE,

        /**
         * The file holds no template, only comments or nothing at all.
         */
        EMPTY,

        /**
         * The file uses an anchor or an alias ({@code &name}, {@code *name}), which templates do not use.
         */
        ANCHOR,

        /**
         * The value has another type than the place expects. Arguments {@code expected} (one of {@code mapping},
         * {@code list}, {@code text}, {@code number}) and {@code found} (one of those, {@code yes-no} or
         * {@code nothing}).
         */
        WRONG_TYPE,

        /**
         * A field the place does not know. Arguments {@code field}, {@code allowed} (the known fields, joined by
         * {@code ", "}) and, when a known field is spelled alike, {@code suggestion}.
         */
        UNKNOWN_FIELD,

        /**
         * A required field is missing. Argument {@code field}.
         */
        MISSING_FIELD,

        /**
         * A field or language appears twice in one mapping. Arguments {@code field} and {@code firstLine}.
         */
        DUPLICATE_FIELD,

        /**
         * The format is one this version of Parison does not read. Arguments {@code found} and {@code supported}.
         */
        FORMAT_UNSUPPORTED,

        /**
         * A list that needs at least one entry is empty. Argument {@code field}.
         */
        LIST_EMPTY,

        /**
         * A text is empty or only white space.
         */
        TEXT_BLANK,

        /**
         * A text is too long. Arguments {@code length} and {@code max}, in UTF-16 units as Parison stores names.
         */
        TEXT_TOO_LONG,

        /**
         * A text contains a control character such as a line break or a tab.
         */
        TEXT_CONTROL,

        /**
         * A folder name starts or ends with white space.
         */
        NAME_SPACE_AT_END,

        /**
         * A folder name contains {@code /} or {@code \}, which separate folders. Argument {@code character}.
         */
        NAME_SEPARATOR,

        /**
         * A folder name is made only of dots.
         */
        NAME_DOTS,

        /**
         * Two folders in the same place have the same name, ignoring case, in one language. Arguments {@code name},
         * {@code firstLine} and {@code language} (the language tag, or the empty string for the names as written).
         */
        NAME_TAKEN,

        /**
         * A translation is keyed by something that is no well-formed BCP 47 language tag. Argument {@code tag}.
         */
        LANGUAGE_TAG,

        /**
         * Two translations are for the same language, differing only in case. Arguments {@code tag} and
         * {@code first}.
         */
        LANGUAGE_DUPLICATE,

        /**
         * A translation of the template holds neither a name nor a description.
         */
        TRANSLATION_EMPTY,

        /**
         * A translation has a description although the template has none to translate.
         */
        TRANSLATION_WITHOUT_DEFAULT,

        /**
         * Folders are nested deeper than {@value FolderTemplate#MAX_DEPTH} levels. Arguments {@code depth} and
         * {@code max}.
         */
        TOO_DEEP,

        /**
         * The template has more than {@value FolderTemplate#MAX_FOLDERS} folders. Argument {@code max}.
         */
        TOO_MANY_FOLDERS,

        /**
         * A module id has the wrong form. Argument {@code id}.
         */
        MODULE_ID,

        /**
         * A folder names a module twice. Arguments {@code id} and {@code firstLine}.
         */
        MODULE_DUPLICATE,

        /**
         * A folder names more than {@value FolderTemplate#MAX_MODULES} modules. Argument {@code max}.
         */
        TOO_MANY_MODULES,

        /**
         * A folder's exported path would be longer than a project allows by default. Only the server reports it,
         * because the length depends on how the export writes names. Arguments {@code length}, {@code max} and
         * {@code language} (as for {@link #NAME_TAKEN}).
         */
        PATH_TOO_LONG;

        /**
         * Returns the stable code of the kind, its name in lower case with hyphens, such as {@code name-taken}.
         *
         * @return the code
         */
        @NotNull
        public String code() {
            return this.name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }
}
