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

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores the server settings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServerSettingEntity
 */
public interface ServerSettingRepository extends JpaRepository<ServerSettingEntity, String> {

    /**
     * Returns the settings whose names start with a text.
     *
     * @param prefix the start of the names, for example {@code smtp.}
     * @return the settings
     */
    @NotNull
    List<ServerSettingEntity> findByNameStartingWith(@NotNull final String prefix);
}
