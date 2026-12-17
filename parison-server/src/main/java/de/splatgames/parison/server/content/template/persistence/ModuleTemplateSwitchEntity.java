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

package de.splatgames.parison.server.content.template.persistence;

import de.splatgames.parison.server.content.template.service.FolderTemplates;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Whether a folder template a module ships is offered, once an administrator has turned it off or on.
 *
 * <p>A shipped template without a row is offered. The row is keyed by the module id and the template's name joined by
 * a colon, and outlives the module, so a template keeps its switch when its module is installed again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderTemplates
 */
@Entity
@Table(name = "module_folder_template")
public class ModuleTemplateSwitchEntity {

    /**
     * The module id and the template's name, joined by a colon.
     */
    @Id
    @Column(name = "template_key")
    @Nullable
    private String key;

    /**
     * Whether people creating a project are offered the template.
     */
    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    /**
     * When the switch last changed.
     */
    @Column(name = "updated_at", nullable = false)
    @Nullable
    private Instant updatedAt;

    /**
     * Who changed it last, or {@code null} once that account is gone.
     */
    @Column(name = "updated_by")
    @Nullable
    private UUID updatedBy;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ModuleTemplateSwitchEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates the switch of a template.
     *
     * @param key     the module id and the template's name, joined by a colon
     * @param enabled whether the template is offered
     * @param at      when it is set
     * @param by      who sets it
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public ModuleTemplateSwitchEntity(@NotNull final String key,
                                      final boolean enabled,
                                      @NotNull final Instant at,
                                      @NotNull final UUID by) {
        this.key = Objects.requireNonNull(key, "key");
        this.enabled = enabled;
        this.updatedAt = Objects.requireNonNull(at, "at");
        this.updatedBy = Objects.requireNonNull(by, "by");
    }

    /**
     * Returns the key.
     *
     * @return the module id and the template's name, joined by a colon
     */
    @NotNull
    public String key() {
        return Objects.requireNonNull(this.key, "key");
    }

    /**
     * Tells whether the template is offered.
     *
     * @return {@code true} if it is offered
     */
    public boolean enabled() {
        return this.enabled;
    }

    /**
     * Returns when the switch last changed.
     *
     * @return the instant
     */
    @NotNull
    public Instant updatedAt() {
        return Objects.requireNonNull(this.updatedAt, "updatedAt");
    }

    /**
     * Returns who changed the switch last.
     *
     * @return the account id, or {@code null} once that account is gone
     */
    @Nullable
    public UUID updatedBy() {
        return this.updatedBy;
    }

    /**
     * Sets the switch.
     *
     * @param on whether the template is offered
     * @param at when it changes
     * @param by who changes it
     * @throws NullPointerException if {@code at} or {@code by} is {@code null}
     */
    public void set(final boolean on, @NotNull final Instant at, @NotNull final UUID by) {
        this.enabled = on;
        this.updatedAt = Objects.requireNonNull(at, "at");
        this.updatedBy = Objects.requireNonNull(by, "by");
    }
}
