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

package de.splatgames.parison.server.platform.modules.persistence;

import de.splatgames.parison.server.platform.modules.service.ModuleNames;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The name a module gave itself when the server last loaded it: one row per module id, kept after the module's jar is
 * gone.
 *
 * <p>A project can keep documents of a module that is no longer installed; this row is what still names them the way
 * the module did. The translations are a compact JSON object by BCP 47 language tag.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleNames
 */
@Entity
@Table(name = "module_name")
public class ModuleNameEntity {

    /**
     * The module id.
     */
    @Id
    @Column(name = "module_id")
    @Nullable
    private String moduleId;

    /**
     * The display name in the module's own language.
     */
    @Column(name = "display_name", nullable = false)
    @Nullable
    private String displayName;

    /**
     * The display name in other languages, as a compact JSON object by language tag.
     */
    @Column(name = "display_names", nullable = false)
    @Nullable
    private String displayNames;

    /**
     * When the server last loaded the module.
     */
    @Column(name = "seen_at", nullable = false)
    @Nullable
    private Instant seenAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ModuleNameEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Records the name of a module seen for the first time.
     *
     * @param moduleId     the module id
     * @param displayName  the display name in the module's own language
     * @param displayNames the translations as a compact JSON object
     * @param seenAt       when the server loaded the module
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleNameEntity(@NotNull final String moduleId,
                            @NotNull final String displayName,
                            @NotNull final String displayNames,
                            @NotNull final Instant seenAt) {
        this.moduleId = Objects.requireNonNull(moduleId, "moduleId");
        this.displayName = Objects.requireNonNull(displayName, "displayName");
        this.displayNames = Objects.requireNonNull(displayNames, "displayNames");
        this.seenAt = Objects.requireNonNull(seenAt, "seenAt");
    }

    /**
     * Returns the module id.
     *
     * @return the id
     */
    @NotNull
    public String moduleId() {
        return Objects.requireNonNull(this.moduleId, "moduleId");
    }

    /**
     * Returns the display name in the module's own language.
     *
     * @return the name
     */
    @NotNull
    public String displayName() {
        return Objects.requireNonNull(this.displayName, "displayName");
    }

    /**
     * Returns the translations of the display name.
     *
     * @return a compact JSON object by language tag
     */
    @NotNull
    public String displayNames() {
        return Objects.requireNonNull(this.displayNames, "displayNames");
    }

    /**
     * Replaces the name with the one the module gives itself now.
     *
     * @param newDisplayName  the display name in the module's own language
     * @param newDisplayNames the translations as a compact JSON object
     * @param at              when the server loaded the module
     * @throws NullPointerException if an argument is {@code null}
     */
    public void seen(@NotNull final String newDisplayName,
                     @NotNull final String newDisplayNames,
                     @NotNull final Instant at) {
        this.displayName = Objects.requireNonNull(newDisplayName, "newDisplayName");
        this.displayNames = Objects.requireNonNull(newDisplayNames, "newDisplayNames");
        this.seenAt = Objects.requireNonNull(at, "at");
    }
}
