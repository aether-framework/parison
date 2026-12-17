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

package de.splatgames.parison.server.identity.profile.persistence;

import de.splatgames.parison.server.identity.profile.service.PreferenceService;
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
 * The preferences of one namespace of a person: in one project, in every project, or of one document.
 *
 * <p>The scope key is the project id as text, {@value #EVERY_PROJECT} for the person's preferences in every project,
 * or {@value #DOCUMENT_PREFIX} and the document id for those of one document; one unique constraint over person, scope
 * key and namespace covers all three. A document's preferences also name the document, so they go when it goes. The
 * value is a compact JSON object.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PreferenceService
 */
@Entity
@Table(name = "preference_set")
public class PreferenceSetEntity {

    /**
     * The scope key of the preferences that apply in every project.
     */
    public static final String EVERY_PROJECT = "*";

    /**
     * What the scope key of a document's preferences starts with, before the document id.
     */
    public static final String DOCUMENT_PREFIX = "document:";

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The person.
     */
    @Column(name = "user_id", nullable = false)
    @Nullable
    private UUID userId;

    /**
     * The project, or {@code null} for every project.
     */
    @Column(name = "project_id")
    @Nullable
    private UUID projectId;

    /**
     * The document, or {@code null} for the preferences of a project or of every project.
     */
    @Column(name = "document_id")
    @Nullable
    private UUID documentId;

    /**
     * The project id as text, {@value #EVERY_PROJECT}, or {@value #DOCUMENT_PREFIX} and the document id.
     */
    @Column(name = "scope_key", nullable = false)
    @Nullable
    private String scopeKey;

    /**
     * The namespace: {@code shell} or a module id.
     */
    @Column(name = "namespace", nullable = false)
    @Nullable
    private String namespace;

    /**
     * The preferences as a compact JSON object.
     */
    @Column(name = "preferences", nullable = false)
    @Nullable
    private String value;

    /**
     * When each setting last changed: a compact JSON object from the setting's path to epoch milliseconds, or
     * {@code null} before the first change that kept it.
     */
    @Column(name = "changes")
    @Nullable
    private String changes;

    /**
     * When the preferences last changed.
     */
    @Column(name = "updated_at", nullable = false)
    @Nullable
    private Instant updatedAt;

    /**
     * The optimistic lock.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected PreferenceSetEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates the preferences of a namespace.
     *
     * @param id        the row id
     * @param userId    the person
     * @param projectId the project, or {@code null} for every project
     * @param namespace the namespace
     * @param value     the preferences as a compact JSON object
     * @param at        when they were written
     * @throws NullPointerException if an argument other than {@code projectId} is {@code null}
     */
    public PreferenceSetEntity(@NotNull final UUID id,
                               @NotNull final UUID userId,
                               @Nullable final UUID projectId,
                               @NotNull final String namespace,
                               @NotNull final String value,
                               @NotNull final Instant at) {
        this(id, userId, projectId, null, namespace, value, at);
    }

    /**
     * Creates the preferences of a namespace in a project, in every project, or of one document.
     *
     * @param id         the row id
     * @param userId     the person
     * @param projectId  the project, or {@code null} for every project
     * @param documentId a document of {@code projectId}, or {@code null} for the preferences of the project itself
     * @param namespace  the namespace
     * @param value      the preferences as a compact JSON object
     * @param at         when they were written
     * @throws NullPointerException     if {@code id}, {@code userId}, {@code namespace}, {@code value} or {@code at}
     *                                  is {@code null}
     * @throws IllegalArgumentException if a document is given without its project
     */
    public PreferenceSetEntity(@NotNull final UUID id,
                               @NotNull final UUID userId,
                               @Nullable final UUID projectId,
                               @Nullable final UUID documentId,
                               @NotNull final String namespace,
                               @NotNull final String value,
                               @NotNull final Instant at) {
        if (documentId != null && projectId == null) {
            throw new IllegalArgumentException("The preferences of a document need its project");
        }
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.projectId = projectId;
        this.documentId = documentId;
        this.scopeKey = documentId == null ? scopeKey(projectId) : documentScopeKey(documentId);
        this.namespace = Objects.requireNonNull(namespace, "namespace");
        this.value = Objects.requireNonNull(value, "value");
        this.updatedAt = Objects.requireNonNull(at, "at");
    }

    /**
     * Returns the scope key of a document.
     *
     * @param documentId the document
     * @return {@value #DOCUMENT_PREFIX} and the document id
     */
    @NotNull
    public static String documentScopeKey(@NotNull final UUID documentId) {
        return DOCUMENT_PREFIX + documentId;
    }

    /**
     * Returns the scope key of a project.
     *
     * @param projectId the project, or {@code null} for every project
     * @return the project id as text, or {@value #EVERY_PROJECT}
     */
    @NotNull
    public static String scopeKey(@Nullable final UUID projectId) {
        return projectId == null ? EVERY_PROJECT : projectId.toString();
    }

    /**
     * Returns the namespace.
     *
     * @return {@code shell} or a module id
     */
    @NotNull
    public String namespace() {
        return Objects.requireNonNull(this.namespace, "namespace");
    }

    /**
     * Returns the preferences.
     *
     * @return a compact JSON object
     */
    @NotNull
    public String value() {
        return Objects.requireNonNull(this.value, "value");
    }

    /**
     * Replaces the preferences.
     *
     * @param newValue the preferences as a compact JSON object
     * @param at       when they were written
     */
    public void replace(@NotNull final String newValue, @NotNull final Instant at) {
        this.value = Objects.requireNonNull(newValue, "newValue");
        this.updatedAt = Objects.requireNonNull(at, "at");
    }

    /**
     * Returns when each setting last changed.
     *
     * @return a compact JSON object from the setting's path to epoch milliseconds, or {@code null} if none is kept
     */
    @Nullable
    public String changes() {
        return this.changes;
    }

    /**
     * Replaces the preferences and when each setting last changed.
     *
     * @param newValue   the preferences as a compact JSON object
     * @param newChanges when each setting last changed, as a compact JSON object
     * @param at         when they were written
     */
    public void replace(@NotNull final String newValue, @NotNull final String newChanges, @NotNull final Instant at) {
        this.value = Objects.requireNonNull(newValue, "newValue");
        this.changes = Objects.requireNonNull(newChanges, "newChanges");
        this.updatedAt = Objects.requireNonNull(at, "at");
    }
}
