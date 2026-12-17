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

/**
 * The document rules: creating, reading, changing, migrating and describing documents.
 *
 * <p>{@link de.splatgames.parison.server.content.document.service.DocumentService} checks content with the module's
 * codec and migrates it with the module's data fixes;
 * {@link de.splatgames.parison.server.content.document.service.DocumentMigrator} runs those fixes and
 * {@link de.splatgames.parison.server.content.document.service.MigrationLimit} bounds how many run at once per user.
 * {@link de.splatgames.parison.server.content.document.service.DocumentSummaries} and
 * {@link de.splatgames.parison.server.content.document.service.DocumentResponses} turn the results into response
 * records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.document.service.DocumentService
 * @see de.splatgames.parison.server.content.document.service.DocumentResponses
 */
package de.splatgames.parison.server.content.document.service;
