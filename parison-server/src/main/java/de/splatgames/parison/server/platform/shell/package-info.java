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
 * Serves the browser shell, including the paths of its client-side routes.
 *
 * <p>The shell is a single page application: a link such as {@code /projects/<id>} is a route of the shell, not a file.
 * {@link de.splatgames.parison.server.platform.shell.ShellConfiguration} answers such paths with the shell's
 * {@code index.html}, so a bookmark or a reload opens the same screen. The shell's paths are no part of the versioned
 * API, so the package has no {@code web.v1} layer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.shell.ShellConfiguration
 */
package de.splatgames.parison.server.platform.shell;
