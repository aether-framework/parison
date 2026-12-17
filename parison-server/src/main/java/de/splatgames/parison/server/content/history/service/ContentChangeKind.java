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

package de.splatgames.parison.server.content.history.service;

import de.splatgames.parison.server.common.web.ApiException;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Why a property of a document's content changed, as the content history records it.
 *
 * <p>A client names the kind of a save with the request header {@value #HEADER}; see {@link #fromLabel(String)}.
 * Only {@link #EDIT} changes are merged with a person's earlier change of the same property.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContentJournal
 */
public enum ContentChangeKind {

    /**
     * A person edited the content; the default.
     */
    EDIT("edit"),

    /**
     * A person wrote an earlier value back from the history.
     */
    RESTORE("restore"),

    /**
     * Content came from a file: an archive import or a format read back into a document.
     */
    IMPORT("import");

    /**
     * The request header of a content save that names its kind.
     */
    public static final String HEADER = "Parison-Change-Kind";

    /**
     * The label stored in the database and accepted in {@value #HEADER}.
     */
    @NotNull
    private final String label;

    /**
     * Creates a constant.
     *
     * @param label the stored label
     */
    ContentChangeKind(@NotNull final String label) {
        this.label = label;
    }

    /**
     * Returns the label stored in the database and accepted in {@value #HEADER}.
     *
     * @return the lower-case label, for example {@code restore}
     */
    @NotNull
    public String label() {
        return this.label;
    }

    /**
     * Reads the kind a save request names.
     *
     * @param label the value of {@value #HEADER}, or {@code null} or blank if the request has none
     * @return the kind; {@link #EDIT} if the request names none
     * @throws ApiException with status 422 if the label names no kind
     */
    @NotNull
    public static ContentChangeKind fromLabel(@Nullable final String label) {
        if (label == null || label.isBlank()) {
            return EDIT;
        }
        final String wanted = label.strip().toLowerCase(Locale.ROOT);
        for (final ContentChangeKind kind : values()) {
            if (kind.label.equals(wanted)) {
                return kind;
            }
        }
        throw ApiException.invalid("The header " + HEADER + " must be edit, restore or import; it is \"" + label
                + "\"");
    }

    /**
     * Returns the kind of a stored label.
     *
     * @param label the stored label
     * @return the kind
     * @throws NullPointerException     if {@code label} is {@code null}
     * @throws IllegalArgumentException if the label names no kind, which means the database was changed by hand
     */
    @NotNull
    public static ContentChangeKind ofStored(@NotNull final String label) {
        Objects.requireNonNull(label, "label");
        for (final ContentChangeKind kind : values()) {
            if (kind.label.equals(label)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("The stored content change kind \"" + label + "\" is unknown");
    }
}
