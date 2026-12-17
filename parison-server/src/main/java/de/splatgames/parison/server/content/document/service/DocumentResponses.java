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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.parison.server.content.document.dto.DocumentViews;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.workspace.activity.service.ActivityRecorder;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Carries out the document endpoints that take more than one step for the acting user.
 *
 * <p>Creating a document reads it back for the response, fetching one records the opening for the user's recent
 * documents, and a migration runs inside the per-user limit of {@link MigrationLimit}. Each of these needs the acting
 * user more than once, so the steps are taken here and a controller hands over the user without holding an entity.
 *
 * <p>The component opens no transaction of its own: every step runs in the transaction its own component declares,
 * in the order the endpoints need them. It is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentService
 */
@Component
public class DocumentResponses {

    /**
     * Applies the document rules.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Describes documents.
     */
    @NotNull
    private final DocumentSummaries summaries;

    /**
     * Records that a user opened a document.
     */
    @NotNull
    private final ActivityRecorder activity;

    /**
     * Tells whether the current request came with an API token.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Limits how many migrations one user runs at the same time.
     */
    @NotNull
    private final MigrationLimit migrations;

    /**
     * Creates the component.
     *
     * @param documents   applies the document rules
     * @param summaries   describes documents
     * @param activity    records that a user opened a document
     * @param currentUser tells whether the current request came with an API token
     * @param migrations  limits how many migrations one user runs at the same time
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentResponses(@NotNull final DocumentService documents,
                             @NotNull final DocumentSummaries summaries,
                             @NotNull final ActivityRecorder activity,
                             @NotNull final CurrentUser currentUser,
                             @NotNull final MigrationLimit migrations) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.summaries = Objects.requireNonNull(summaries, "summaries");
        this.activity = Objects.requireNonNull(activity, "activity");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.migrations = Objects.requireNonNull(migrations, "migrations");
    }

    /**
     * Creates a document with the initial content its module declares and describes it with that content.
     *
     * @param projectId the project id
     * @param moduleId  the module that owns the document type
     * @param typeName  the document type
     * @param name      the document name
     * @param folderId  the folder to create it in, or {@code null} for the top of the project
     * @param user      the acting user
     * @return the new document with its content; its summary carries the id
     */
    @NotNull
    public DocumentViews.Document create(@NotNull final UUID projectId,
                                         @Nullable final String moduleId,
                                         @Nullable final String typeName,
                                         @Nullable final String name,
                                         @Nullable final UUID folderId,
                                         @NotNull final UserEntity user) {
        final DocumentEntity created = this.documents.create(projectId, moduleId, typeName, name, folderId, user);
        return this.summaries.of(this.documents.read(projectId, created.id(), user));
    }

    /**
     * Reads a document with its content and, if asked to, records that the user opened it.
     *
     * <p>The opening is recorded only when {@code open} is set and the request did not come with an API token: a
     * tool that reads documents does not move them in a person's recent documents.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param open       whether the request counts as opening the document
     * @param headOnly   whether a document stored in parts is read with its head alone
     * @param user       the acting user
     * @return the document and its content in the current data version
     */
    @NotNull
    public DocumentContent read(@NotNull final UUID projectId,
                                @NotNull final UUID documentId,
                                final boolean open,
                                final boolean headOnly,
                                @NotNull final UserEntity user) {
        final DocumentContent read = this.documents.read(projectId, documentId, user, headOnly);
        if (open && !this.currentUser.viaApiToken()) {
            this.activity.opened(user, documentId);
        }
        return read;
    }

    /**
     * Brings content to the current data version of its document type, within the user's migration limit.
     *
     * <p>The acting user is the first parameter, so a caller that converts the data version from the request body
     * in the argument list resolves the account before the conversion can refuse the body.
     *
     * @param user        the acting user
     * @param projectId   the project id
     * @param documentId  the document id naming the document type
     * @param content     the content to migrate
     * @param dataVersion the data version the content is in
     * @return the migrated content and its data version
     */
    @NotNull
    public DocumentViews.MigrationResponse migrate(@NotNull final UserEntity user,
                                                   @NotNull final UUID projectId,
                                                   @NotNull final UUID documentId,
                                                   @Nullable final JsonNode content,
                                                   @Nullable final Integer dataVersion) {
        return this.migrations.run(user.id(), () -> response(this.documents.migrate(projectId, documentId, content,
                dataVersion, user)));
    }

    /**
     * Describes migrated content as the migrations endpoint returns it.
     *
     * @param migrated the result of the migration
     * @return the response body
     */
    @NotNull
    private static DocumentViews.MigrationResponse response(@NotNull final DocumentService.MigratedContent migrated) {
        return new DocumentViews.MigrationResponse(migrated.content(), migrated.dataVersion());
    }
}
