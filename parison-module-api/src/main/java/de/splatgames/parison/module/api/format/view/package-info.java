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
 * Export views: records a module maps its documents to, so that other modules can contribute file formats for them
 * without depending on how the documents are stored.
 *
 * <p>The owning module names a view with an {@link de.splatgames.parison.module.api.format.view.ExportViewRef} and
 * maps to it with an {@link de.splatgames.parison.module.api.format.view.ExportViewMapper}; another module writes it
 * with a {@link de.splatgames.parison.module.api.format.view.ViewFormat}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.module.api.format.view;
