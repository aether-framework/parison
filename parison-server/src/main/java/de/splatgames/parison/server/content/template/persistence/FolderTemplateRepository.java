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

import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores the folder templates server administrators uploaded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface FolderTemplateRepository extends JpaRepository<FolderTemplateEntity, UUID> {

    /**
     * Lists every uploaded template by name, then by id.
     *
     * @return the templates
     */
    @NotNull
    List<FolderTemplateEntity> findAllByOrderByNameAscIdAsc();
}
