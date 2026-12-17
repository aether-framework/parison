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

package de.splatgames.parison.server.content.folder.persistence;

import de.splatgames.parison.server.content.folder.service.FolderAccess;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One team or person a restricted folder admits: the table {@code folder_rule}.
 *
 * <p>Rows are written and deleted, never changed. A rule only counts while its folder's matching restriction flag is
 * set; see {@link FolderAccess} for how rules combine down the tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderRuleRepository
 */
@Entity
@Table(name = "folder_rule")
public class FolderRuleEntity {

    /**
     * Whether a rule admits to seeing or to changing a folder.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Scope {

        /**
         * The rule admits to seeing the folder and what is in it.
         */
        VIEW,

        /**
         * The rule admits to changing the folder and what is in it.
         */
        CHANGE
    }

    /**
     * Whom a rule names.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum PrincipalKind {

        /**
         * A team; its members are admitted.
         */
        TEAM,

        /**
         * One person.
         */
        USER
    }

    /**
     * The rule id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The folder the rule belongs to.
     */
    @Column(name = "folder_id", nullable = false)
    @Nullable
    private UUID folderId;

    /**
     * What the rule admits to.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, length = 8)
    @Nullable
    private Scope scope;

    /**
     * Whether the rule names a team or a person.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "principal_kind", nullable = false, length = 8)
    @Nullable
    private PrincipalKind principalKind;

    /**
     * The id of the team or the person.
     */
    @Column(name = "principal_id", nullable = false)
    @Nullable
    private UUID principalId;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected FolderRuleEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates a rule.
     *
     * @param id            the rule id
     * @param folderId      the folder
     * @param scope         what the rule admits to
     * @param principalKind whether it names a team or a person
     * @param principalId   the team or the person
     * @throws NullPointerException if an argument is {@code null}
     */
    public FolderRuleEntity(@NotNull final UUID id,
                            @NotNull final UUID folderId,
                            @NotNull final Scope scope,
                            @NotNull final PrincipalKind principalKind,
                            @NotNull final UUID principalId) {
        this.id = Objects.requireNonNull(id, "id");
        this.folderId = Objects.requireNonNull(folderId, "folderId");
        this.scope = Objects.requireNonNull(scope, "scope");
        this.principalKind = Objects.requireNonNull(principalKind, "principalKind");
        this.principalId = Objects.requireNonNull(principalId, "principalId");
    }

    /**
     * Returns the rule id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the folder the rule belongs to.
     *
     * @return the folder id
     */
    @NotNull
    public UUID folderId() {
        return Objects.requireNonNull(this.folderId, "folderId");
    }

    /**
     * Returns what the rule admits to.
     *
     * @return the scope
     */
    @NotNull
    public Scope scope() {
        return Objects.requireNonNull(this.scope, "scope");
    }

    /**
     * Returns whether the rule names a team or a person.
     *
     * @return the kind
     */
    @NotNull
    public PrincipalKind principalKind() {
        return Objects.requireNonNull(this.principalKind, "principalKind");
    }

    /**
     * Returns the team or the person the rule names.
     *
     * @return the id
     */
    @NotNull
    public UUID principalId() {
        return Objects.requireNonNull(this.principalId, "principalId");
    }
}
