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

package de.splatgames.parison.server.platform.settings.persistence;

import de.splatgames.parison.server.platform.settings.service.ServerSettings;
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
 * One stored server setting: the table {@code server_setting}.
 *
 * <p>A setting is a name and a text value; {@link ServerSettings} gives the values their types and is the only code
 * that changes them. Rows whose name starts with {@code lock.} hold no setting: they are locked to run a check and a
 * change alone.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServerSettingRepository
 */
@Entity
@Table(name = "server_setting")
public class ServerSettingEntity {

    /**
     * The name of the setting, for example {@code public-url}.
     */
    @Id
    @Nullable
    private String name;

    /**
     * The value as text; a secret is sealed.
     */
    @Column(name = "setting_value", nullable = false)
    @Nullable
    private String value;

    /**
     * When the value was last changed.
     */
    @Column(name = "updated_at", nullable = false)
    @Nullable
    private Instant updatedAt;

    /**
     * Who last changed it, or {@code null} for the host or the server.
     */
    @Column(name = "updated_by")
    @Nullable
    private UUID updatedBy;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ServerSettingEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates a setting.
     *
     * @param name      the name
     * @param value     the value as text
     * @param updatedAt when it was set
     * @param updatedBy who set it, or {@code null}
     * @throws NullPointerException if {@code name}, {@code value} or {@code updatedAt} is {@code null}
     */
    public ServerSettingEntity(@NotNull final String name,
                               @NotNull final String value,
                               @NotNull final Instant updatedAt,
                               @Nullable final UUID updatedBy) {
        this.name = Objects.requireNonNull(name, "name");
        this.value = Objects.requireNonNull(value, "value");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        this.updatedBy = updatedBy;
    }

    /**
     * Returns the name.
     *
     * @return the name
     */
    @NotNull
    public String name() {
        return Objects.requireNonNull(this.name, "name");
    }

    /**
     * Returns the value.
     *
     * @return the value as text
     */
    @NotNull
    public String value() {
        return Objects.requireNonNull(this.value, "value");
    }

    /**
     * Returns when the value was last changed.
     *
     * @return the time
     */
    @NotNull
    public Instant updatedAt() {
        return Objects.requireNonNull(this.updatedAt, "updatedAt");
    }

    /**
     * Returns who last changed the value.
     *
     * @return the account id, or {@code null} for the host or the server
     */
    @Nullable
    public UUID updatedBy() {
        return this.updatedBy;
    }

    /**
     * Replaces the value.
     *
     * @param newValue the new value
     * @param when     when it changed
     * @param who      who changed it, or {@code null}
     * @throws NullPointerException if {@code newValue} or {@code when} is {@code null}
     */
    public void change(@NotNull final String newValue, @NotNull final Instant when, @Nullable final UUID who) {
        this.value = Objects.requireNonNull(newValue, "newValue");
        this.updatedAt = Objects.requireNonNull(when, "when");
        this.updatedBy = who;
    }
}
