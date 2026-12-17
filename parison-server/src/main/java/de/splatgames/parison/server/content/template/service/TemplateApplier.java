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

package de.splatgames.parison.server.content.template.service;

import de.splatgames.parison.module.api.template.FolderTemplate;
import de.splatgames.parison.module.api.template.FolderTemplateCheck;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.persistence.FolderRepository;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.content.template.dto.FolderTemplateViews;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Starts a new project's folders from a template: one the server offers, or the person's own file.
 *
 * <p>The folders are created from the top down through {@link FolderService#create(UUID, UUID, String, UserEntity)},
 * so every rule of folders made by hand holds: names, the project's limits, and the project's activity, which records
 * each folder. They are created in one transaction: a template that fails part way creates nothing.
 *
 * <p>A template starts a project; it is not merged into one. A project that already holds a folder or a document is
 * refused, and so is a person who is not one of the project's administrators or owners: they see every folder, so the
 * refusal never tells anyone of a folder hidden from them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderTemplates
 */
@Service
public class TemplateApplier {

    /**
     * The templates the server offers.
     */
    @NotNull
    private final FolderTemplates templates;

    /**
     * Creates the folders.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Checks the person's role.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Tells whether the project holds folders.
     */
    @NotNull
    private final FolderRepository folderRows;

    /**
     * Tells whether the project holds documents.
     */
    @NotNull
    private final DocumentRepository documentRows;

    /**
     * Creates the service.
     *
     * @param templates    the templates the server offers
     * @param folders      creates the folders
     * @param projects     checks the person's role
     * @param folderRows   tells whether the project holds folders
     * @param documentRows tells whether the project holds documents
     * @throws NullPointerException if an argument is {@code null}
     */
    public TemplateApplier(@NotNull final FolderTemplates templates,
                           @NotNull final FolderService folders,
                           @NotNull final ProjectService projects,
                           @NotNull final FolderRepository folderRows,
                           @NotNull final DocumentRepository documentRows) {
        this.templates = Objects.requireNonNull(templates, "templates");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.folderRows = Objects.requireNonNull(folderRows, "folderRows");
        this.documentRows = Objects.requireNonNull(documentRows, "documentRows");
    }

    /**
     * Creates a new project's folders from a template.
     *
     * @param projectId   the project
     * @param user        the person, an administrator or owner of the project
     * @param application the template or the person's own YAML, and the language to name the folders in
     * @return how many folders were created, or the problems of the person's own file; nothing is created then
     * @throws ApiException with status 404 if the project does not exist or the person cannot reach it, or the
     *                      template is not offered; 403 if the person is no administrator or owner of the project;
     *                      409 if the project already holds a folder or a document; 422 if neither or both of
     *                      template and source are given, or the language is no language tag
     */
    @NotNull
    @Transactional
    public FolderTemplateViews.Applied apply(@NotNull final UUID projectId,
                         @NotNull final UserEntity user,
                         @NotNull final FolderTemplateViews.Application application) {
        Objects.requireNonNull(application, "application");
        this.projects.require(projectId, user, ProjectRole.ADMIN);
        final String language = application.language();
        if (language != null && !ProgressFacet.isLanguageTag(language)) {
            throw ApiException.invalid("The language \"" + language + "\" is no language tag; use a tag such as de");
        }
        if ((application.template() == null) == (application.source() == null)) {
            throw ApiException.invalid("Give either the id of a template or the text of your own, not both");
        }
        final FolderTemplate template;
        if (application.template() != null) {
            template = this.templates.findOffered(application.template()).orElseThrow(() -> ApiException.notFound(
                    "There is no folder template " + application.template() + " to start from"));
        } else {
            final FolderTemplateCheck check = FolderTemplates.check(Objects.requireNonNull(application.source()));
            if (!check.ok()) {
                return new FolderTemplateViews.Applied(0, this.templates.checkView(application.source())
                        .problems());
            }
            template = check.require();
        }
        this.folders.lock(projectId);
        if (!this.folderRows.findByProjectIdOrderByIdAsc(projectId).isEmpty()
                || !this.documentRows.findByProjectIdAndFolderIdIsNullOrderByIdAsc(projectId).isEmpty()) {
            throw ApiException.conflict("The project already holds folders or documents; a template starts a new "
                    + "project");
        }
        final int created = this.create(projectId, null, template.folders(), language, user);
        return new FolderTemplateViews.Applied(created, List.of());
    }

    /**
     * Creates the folders of one place and everything inside them.
     *
     * @param projectId the project
     * @param parentId  the folder to create them in, or {@code null} for the top
     * @param folders   the folders
     * @param language  the language to name them in, or {@code null} for the names as written
     * @param user      the person
     * @return how many folders were created
     */
    private int create(@NotNull final UUID projectId,
                       @Nullable final UUID parentId,
                       @NotNull final List<FolderTemplate.Folder> folders,
                       @Nullable final String language,
                       @NotNull final UserEntity user) {
        int created = 0;
        for (final FolderTemplate.Folder folder : folders) {
            final String name = language == null ? folder.name().text() : folder.name().in(language);
            final FolderViews.Folder made = this.folders.create(projectId, parentId, name, user);
            created += 1 + this.create(projectId, made.id(), folder.folders(), language, user);
        }
        return created;
    }
}
