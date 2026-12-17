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
package de.splatgames.parison.server.platform.legal.agreement.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The request and response records of agreements to the operator's legal documents.
 *
 * <p>An agreement names a version of a document, the language the person read and the hash of that text. It
 * counts for later versions published without asking everyone again.
 *
 * <p>All records are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgreementViews {

    /**
     * Not instantiable: the class only groups records.
     */
    private AgreementViews() {
        throw new AssertionError("no instances");
    }

    /**
     * A version the person still has to agree to, with the text to show.
     *
     * @param slug        the document's slug
     * @param kind        the kind of document
     * @param label       the version's label
     * @param title       the title in {@code language}
     * @param language    the language of the text
     * @param summary     a short summary, or {@code null}
     * @param changeNote  what changed against the version before, or {@code null}
     * @param body        the Markdown text
     * @param sha256      the hash to send back when agreeing
     * @param effectiveAt the day the version applies from, or {@code null}
     * @param first       whether the person never agreed to any version of the document
     */
    @Schema(description = "A version the person still has to agree to, with the text to show.")
    public record Pending(
            @Schema(description = "The document's slug.", example = "terms") @NotNull String slug,
            @Schema(description = "The kind of document.", example = "TERMS") @NotNull String kind,
            @Schema(description = "The version's label.", example = "2026-12") @NotNull String label,
            @Schema(description = "The title.") @NotNull String title,
            @Schema(description = "The language of the text.", example = "en") @NotNull String language,
            @Schema(description = "A short summary.") @Nullable String summary,
            @Schema(description = "What changed against the version before.") @Nullable String changeNote,
            @Schema(description = "The text as Markdown.") @NotNull String body,
            @Schema(description = "The SHA-256 of the text shown, sent back unchanged when agreeing.")
            @NotNull String sha256,
            @Schema(description = "The day the version applies from, a plain date.", example = "2026-12-01")
            @Nullable LocalDate effectiveAt,
            @Schema(description = "Whether the person never agreed to any version of the document; otherwise the "
                    + "text changed since they did.") boolean first) {

        /**
         * Checks the values.
         *
         * @throws NullPointerException if a required value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Pending {
            Objects.requireNonNull(slug, "slug");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(language, "language");
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(sha256, "sha256");
        }
    }

    /**
     * The versions the person still has to agree to.
     *
     * @param pending the versions, in the order of the documents; empty when nothing is asked
     */
    @Schema(description = "The versions the signed-in person still has to agree to.")
    public record PendingList(@NotNull @Unmodifiable List<Pending> pending) {

        /**
         * Copies the list.
         */
        @SuppressWarnings("RequireJavadocComplete")
        public PendingList {
            pending = List.copyOf(pending);
        }
    }

    /**
     * One agreement a person gave.
     *
     * @param slug       the document's slug
     * @param label      the version's label
     * @param language   the language the person read
     * @param sha256     the hash of the text they read
     * @param acceptedAt when they agreed
     * @param valid      whether it still counts for the current version
     */
    @Schema(description = "One agreement the person gave.")
    public record Agreement(
            @Schema(description = "The document's slug.") @NotNull String slug,
            @Schema(description = "The version's label.") @NotNull String label,
            @Schema(description = "The language the person read.") @NotNull String language,
            @Schema(description = "The SHA-256 of the text they read.") @NotNull String sha256,
            @Schema(description = "When they agreed.") @NotNull Instant acceptedAt,
            @Schema(description = "Whether it still counts for the document's current version.") boolean valid) {

        /**
         * Checks the values.
         *
         * @throws NullPointerException if a value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Agreement {
            Objects.requireNonNull(slug, "slug");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(language, "language");
            Objects.requireNonNull(sha256, "sha256");
            Objects.requireNonNull(acceptedAt, "acceptedAt");
        }
    }

    /**
     * Every agreement a person gave.
     *
     * @param agreements the agreements, newest first
     */
    @Schema(description = "Every agreement the signed-in person gave, newest first.")
    public record Mine(@NotNull @Unmodifiable List<Agreement> agreements) {

        /**
         * Copies the list.
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Mine {
            agreements = List.copyOf(agreements);
        }
    }

    /**
     * An agreement to one or more versions, all or nothing.
     *
     * @param versions the versions with the hash of the text shown
     */
    @Schema(description = "An agreement to one or more versions; all are recorded or none.")
    public record Accept(@Schema(description = "The versions.") @Nullable List<AcceptVersion> versions) {
    }

    /**
     * One version agreed to.
     *
     * @param slug   the document's slug
     * @param label  the label of the version shown
     * @param sha256 the hash of the text shown
     */
    @Schema(description = "One version agreed to, with the hash of the text that was shown.")
    public record AcceptVersion(
            @Schema(description = "The document's slug.", example = "terms") @Nullable String slug,
            @Schema(description = "The label of the version shown.", example = "2026-12") @Nullable String label,
            @Schema(description = "The sha256 the text was shown with.") @Nullable String sha256) {
    }

    /**
     * The current version of a document, named when an agreement was stale.
     *
     * @param slug  the document's slug
     * @param label the label of its current version
     */
    @Schema(description = "The current version of a document.")
    public record Current(@NotNull String slug, @NotNull String label) {

        /**
         * Checks the values.
         *
         * @throws NullPointerException if a value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Current {
            Objects.requireNonNull(slug, "slug");
            Objects.requireNonNull(label, "label");
        }
    }

    /**
     * A person who agreed to a version, as an administrator sees it.
     *
     * @param username    the account name
     * @param displayName the display name
     * @param label       the label of the version they agreed to, which may be an earlier one of the same round
     * @param language    the language they read
     * @param sha256      the hash of the text they read
     * @param acceptedAt  when they agreed
     */
    @Schema(description = "A person whose agreement counts for the version.")
    public record Agreed(
            @Schema(description = "The account name.") @NotNull String username,
            @Schema(description = "The display name.") @NotNull String displayName,
            @Schema(description = "The label of the version they agreed to; an earlier version of the same round "
                    + "counts too.") @NotNull String label,
            @Schema(description = "The language they read.") @NotNull String language,
            @Schema(description = "The SHA-256 of the text they read.") @NotNull String sha256,
            @Schema(description = "When they agreed.") @NotNull Instant acceptedAt) {

        /**
         * Checks the values.
         *
         * @throws NullPointerException if a value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Agreed {
            Objects.requireNonNull(username, "username");
            Objects.requireNonNull(displayName, "displayName");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(language, "language");
            Objects.requireNonNull(sha256, "sha256");
            Objects.requireNonNull(acceptedAt, "acceptedAt");
        }
    }

    /**
     * An active person whose agreement to a version is missing.
     *
     * @param username    the account name
     * @param displayName the display name
     */
    @Schema(description = "An active person who has not agreed to the version.")
    public record Missing(@Schema(description = "The account name.") @NotNull String username,
                          @Schema(description = "The display name.") @NotNull String displayName) {

        /**
         * Checks the values.
         *
         * @throws NullPointerException if a value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Missing {
            Objects.requireNonNull(username, "username");
            Objects.requireNonNull(displayName, "displayName");
        }
    }

    /**
     * Who agreed to a version and who has not.
     *
     * @param slug    the document's slug
     * @param label   the version's label
     * @param agreed  the people whose agreement counts, by account name
     * @param pending the active people without one, by account name
     */
    @Schema(description = "Who agreed to a version of a document and which active people have not.")
    public record DocumentAgreements(
            @Schema(description = "The document's slug.") @NotNull String slug,
            @Schema(description = "The version's label.") @NotNull String label,
            @Schema(description = "The people whose agreement counts.") @NotNull @Unmodifiable List<Agreed> agreed,
            @Schema(description = "The active people without one.") @NotNull @Unmodifiable List<Missing> pending) {

        /**
         * Checks the values and copies the lists.
         *
         * @throws NullPointerException if a value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DocumentAgreements {
            Objects.requireNonNull(slug, "slug");
            Objects.requireNonNull(label, "label");
            agreed = List.copyOf(agreed);
            pending = List.copyOf(pending);
        }
    }
}
