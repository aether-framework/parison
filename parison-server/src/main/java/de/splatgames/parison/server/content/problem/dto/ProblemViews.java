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

package de.splatgames.parison.server.content.problem.dto;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The response bodies of the problem endpoints and of the agent tool that reads problems.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.problem.web.v1.ProblemController
 */
public final class ProblemViews {

    /**
     * The source of the problems the core finds itself, such as broken references.
     */
    public static final String CORE = "core";

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private ProblemViews() {
    }

    /**
     * The problems of a project or of one document, as the person or agent asking sees them.
     *
     * @param problems the problems, ordered by document name, document id, source and position
     * @param checking whether a check has not yet seen the latest stored state, so the list may change shortly
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProblemList", description = "The problems of the documents the person asking sees.")
    public record Listing(
            @ArraySchema(arraySchema = @Schema(description = "The problems, ordered by document name, then by source "
                    + "and the order their check reported them.")) @NotNull @Unmodifiable List<Item> problems,
            @Schema(description = "True while a check has not yet seen the latest stored documents; the list may "
                    + "change once it has.") boolean checking) {

        /**
         * Copies the problems.
         *
         * @throws NullPointerException if {@code problems} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Listing {
            problems = List.copyOf(problems);
        }
    }

    /**
     * One problem.
     *
     * @param source          {@value #CORE} for problems the core finds, or the id of the module whose check found it
     * @param code            what kind of problem it is, stable for its source
     * @param severity        {@code error}, {@code warning} or {@code info}
     * @param message         what is wrong, for people, in the language its source writes in
     * @param translations    the message in other languages by language tag, sorted; empty if it is not translated
     * @param documentId      the document it lies in
     * @param documentName    that document's name
     * @param part            the part of the document it lies in, or {@code null} for content outside parts
     * @param path            where in the document or part, as the source wrote it
     * @param fixes           the fixes its check offers; empty for none
     * @param documentVersion the version of the document the source looked at
     * @param computedAt      when its check ran, or {@code null} for a problem computed as it is asked for
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Problem", description = "Something wrong in a document, found by the core or by a module's "
            + "check.")
    public record Item(
            @Schema(description = "\"core\" for problems the core finds, such as broken references, or the id of the "
                    + "module whose check found it.", example = "core") @NotNull String source,
            @Schema(description = "What kind of problem it is; stable for its source.", example = "missing-target")
            @NotNull String code,
            @Schema(description = "How grave it is.", allowableValues = {"error", "warning", "info"})
            @NotNull String severity,
            @Schema(description = "What is wrong, written for people, in the language its source writes in, "
                    + "usually English.") @NotNull String message,
            @Schema(description = "The message in other languages, by BCP 47 language tag; the browser shows the one "
                    + "that fits the person's language, else the message. Empty if it is not translated.",
                    example = "{\"de\": \"Verweist auf etwas, das fehlt oder das du nicht sehen kannst.\"}")
            @NotNull @Unmodifiable Map<String, String> translations,
            @Schema(description = "The document the problem lies in.") @NotNull UUID documentId,
            @Schema(description = "That document's name.") @NotNull String documentName,
            @Schema(description = "The part of the document it lies in; null for content outside parts.",
                    nullable = true) @Nullable String part,
            @Schema(description = "Where in the document or part: a JSON pointer for broken references, the path a "
                    + "module's check named otherwise.", example = "/lines/2") @NotNull String path,
            @ArraySchema(arraySchema = @Schema(description = "The fixes the check offers; empty for none."))
            @NotNull @Unmodifiable List<Fix> fixes,
            @Schema(description = "The version of the document the source looked at.") long documentVersion,
            @Schema(description = "When its check ran; null for problems computed as they are asked for.",
                    nullable = true) @Nullable Instant computedAt) {

        /**
         * Validates the components and copies the translations and the fixes.
         *
         * @throws NullPointerException if a component other than {@code part} or {@code computedAt} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Item {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(severity, "severity");
            Objects.requireNonNull(message, "message");
            translations = Collections.unmodifiableMap(new TreeMap<>(translations));
            Objects.requireNonNull(documentId, "documentId");
            Objects.requireNonNull(documentName, "documentName");
            Objects.requireNonNull(path, "path");
            fixes = List.copyOf(fixes);
        }
    }

    /**
     * A fix a check offers for a problem: an action of a module with its input.
     *
     * @param title  what the fix does, for people
     * @param action the action's id
     * @param input  the action's input as JSON text, or {@code null} if it could not be written
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProblemFix", description = "A fix a check offers: an action of a module and its input.")
    public record Fix(
            @Schema(description = "What the fix does, written for people.") @NotNull String title,
            @Schema(description = "The id of the action that applies it.") @NotNull String action,
            @Schema(description = "The action's input as JSON text; null if it could not be written.",
                    nullable = true) @Nullable String input) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code title} or {@code action} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Fix {
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(action, "action");
        }
    }
}
