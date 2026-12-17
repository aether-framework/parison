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
 * Folder templates: trees of folders a new project can start with, written in YAML against a published JSON Schema.
 *
 * <p>{@link FolderTemplate#read(String)} reads and checks a template and returns either the template or every
 * {@link TemplateProblem} with its line and column; {@link FolderTemplate#schema()} returns the schema. A module ships
 * templates with {@link de.splatgames.parison.module.api.ModuleSpec#folderTemplate(String)} and checks them in its
 * tests with {@link de.splatgames.parison.module.api.testing.ModuleTester#folderTemplates()}.
 *
 * <p>The types of the package are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderTemplate
 */
package de.splatgames.parison.module.api.template;
