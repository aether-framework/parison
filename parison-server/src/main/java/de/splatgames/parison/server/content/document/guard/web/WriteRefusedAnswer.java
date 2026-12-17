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

package de.splatgames.parison.server.content.document.guard.web;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ApiProblemHandler;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.DocumentChange;
import de.splatgames.parison.server.content.document.guard.WriteRefused;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Answers a refused write of a module's document with {@code 403} and the problem type
 * {@link ProblemType#WRITE_REFUSED}.
 *
 * <p>The problem document carries the member {@code refused}, one entry per refused change in the order the write
 * held them:
 * <pre>{@code
 * {"type":"urn:parison:problem:write-refused","title":"Not allowed here","status":403,
 *  "detail":"You may not change this value here; it is kept for you to copy or discard",
 *  "refused":[{"path":"/entries/{0193}/texts/de/text"},{"part":"grid/ground/3,-2","objectId":null}]}
 * }</pre>
 * Nothing of the write was stored. The handler is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class WriteRefusedAnswer {

    /**
     * Writes the problem documents of every refusal.
     */
    @NotNull
    private final ApiProblemHandler problems;

    /**
     * Creates the handler.
     *
     * @param problems writes the problem documents of every refusal
     * @throws NullPointerException if {@code problems} is {@code null}
     */
    public WriteRefusedAnswer(@NotNull final ApiProblemHandler problems) {
        this.problems = Objects.requireNonNull(problems, "problems");
    }

    /**
     * Answers a refused write.
     *
     * @param refused the refusal
     * @param request the refused request
     * @return the problem document, with status {@code 403}
     */
    @NotNull
    @ExceptionHandler(WriteRefused.class)
    public ResponseEntity<ProblemDetail> handle(@NotNull final WriteRefused refused,
                                                @NotNull final HttpServletRequest request) {
        return this.problems.handle(problem(refused), request);
    }

    /**
     * Turns a refusal into the refusal of a request.
     *
     * @param refused the refusal
     * @return the exception, with status {@code 403}, the type {@link ProblemType#WRITE_REFUSED} and the member
     *         {@code refused}
     * @throws NullPointerException if {@code refused} is {@code null}
     */
    @NotNull
    public static ApiException problem(@NotNull final WriteRefused refused) {
        return ApiException.forbidden(ProblemType.WRITE_REFUSED, Objects.requireNonNull(refused, "refused")
                .getMessage()).with("refused", entries(refused.refused()));
    }

    /**
     * Describes the refused changes as the problem document lists them.
     *
     * @param changes the refused changes
     * @return one entry per change, in their order
     */
    @NotNull
    @Unmodifiable
    static List<Map<String, Object>> entries(@NotNull final List<DocumentChange> changes) {
        final List<Map<String, Object>> entries = new ArrayList<>(changes.size());
        for (final DocumentChange change : changes) {
            final Map<String, Object> entry = new LinkedHashMap<>();
            switch (change) {
                case DocumentChange.Leaf leaf -> entry.put("path", leaf.path().toString());
                case DocumentChange.Part part -> {
                    entry.put("part", part.key().value());
                    entry.put("objectId", part.objectId());
                }
            }
            entries.add(entry);
        }
        return List.copyOf(entries);
    }
}
