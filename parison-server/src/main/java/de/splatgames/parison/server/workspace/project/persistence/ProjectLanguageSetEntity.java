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

package de.splatgames.parison.server.workspace.project.persistence;

import de.splatgames.parison.server.workspace.project.service.ProjectLanguageStore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The languages a project's game ships in: one row per project that named any, keyed by the project.
 *
 * <p>The list is compact JSON text in the order people see the languages; the source language is one of them. The
 * version is an optimistic lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectLanguageStore
 */
@Entity
@Table(name = "project_language_set")
public class ProjectLanguageSetEntity {

    /**
     * The project.
     */
    @Id
    @Column(name = "project_id")
    @Nullable
    private UUID projectId;

    /**
     * The source language, or {@code null} if the project names none.
     */
    @Column(name = "source_language")
    @Nullable
    private String sourceLanguage;

    /**
     * Every language as a compact JSON array.
     */
    @Column(name = "languages", nullable = false)
    @Nullable
    private String languages;

    /**
     * When the languages last changed.
     */
    @Column(name = "updated_at", nullable = false)
    @Nullable
    private Instant updatedAt;

    /**
     * Who last changed them, or {@code null} if the account is gone.
     */
    @Column(name = "updated_by")
    @Nullable
    private UUID updatedBy;

    /**
     * The optimistic lock.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ProjectLanguageSetEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Records the first languages of a project.
     *
     * @param projectId      the project
     * @param sourceLanguage the source language, or {@code null}
     * @param languages      every language as a compact JSON array
     * @param at             when they were named
     * @param by             who named them
     * @throws NullPointerException if an argument other than {@code sourceLanguage} is {@code null}
     */
    public ProjectLanguageSetEntity(@NotNull final UUID projectId,
                                    @Nullable final String sourceLanguage,
                                    @NotNull final String languages,
                                    @NotNull final Instant at,
                                    @NotNull final UUID by) {
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.sourceLanguage = sourceLanguage;
        this.languages = Objects.requireNonNull(languages, "languages");
        this.updatedAt = Objects.requireNonNull(at, "at");
        this.updatedBy = Objects.requireNonNull(by, "by");
    }

    /**
     * Returns the source language.
     *
     * @return the tag, or {@code null} if the project names none
     */
    @Nullable
    public String sourceLanguage() {
        return this.sourceLanguage;
    }

    /**
     * Returns every language.
     *
     * @return a compact JSON array
     */
    @NotNull
    public String languages() {
        return Objects.requireNonNull(this.languages, "languages");
    }

    /**
     * Returns the optimistic lock version.
     *
     * @return the version, 0 for a new row
     */
    public long version() {
        return this.version;
    }

    /**
     * Replaces the languages.
     *
     * @param newSource    the source language, or {@code null}
     * @param newLanguages every language as a compact JSON array
     * @param at           when they changed
     * @param by           who changed them
     * @throws NullPointerException if an argument other than {@code newSource} is {@code null}
     */
    public void change(@Nullable final String newSource,
                       @NotNull final String newLanguages,
                       @NotNull final Instant at,
                       @NotNull final UUID by) {
        this.sourceLanguage = newSource;
        this.languages = Objects.requireNonNull(newLanguages, "newLanguages");
        this.updatedAt = Objects.requireNonNull(at, "at");
        this.updatedBy = Objects.requireNonNull(by, "by");
    }
}
