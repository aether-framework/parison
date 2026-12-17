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
 * The request and response records of the project endpoints.
 *
 * <p>The records are grouped in {@link de.splatgames.parison.server.workspace.project.dto.ProjectViews}.
 * {@link de.splatgames.parison.server.workspace.project.dto.ProjectViews.Rename} is shared with the document endpoints,
 * which rename documents with the same body.
 *
 * <p>The records are shared by the services and by every API version, so they name nothing from a web or persistence
 * package. A later API version that needs a different shape declares its own records in its {@code web.v2.dto} package
 * and leaves these unchanged.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.workspace.project.dto.ProjectViews
 */
package de.splatgames.parison.server.workspace.project.dto;
