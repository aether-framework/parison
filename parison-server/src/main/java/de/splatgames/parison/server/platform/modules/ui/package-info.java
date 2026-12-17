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
 * The browser UIs of modules: the checked bundles and the shell's manifest they are checked against.
 *
 * <p>{@link de.splatgames.parison.server.platform.modules.ui.UiBundle} holds a module's UI files in memory after
 * checking them against the module's manifest and the library versions in
 * {@link de.splatgames.parison.server.platform.modules.ui.ShellManifest}. Loading a jar and serving a development
 * folder go through the same check, so the package depends on neither.
 * {@link de.splatgames.parison.server.platform.modules.ui.ShellManifests} loads the manifest from where the shell build
 * put it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.modules.ui.UiBundle
 * @see de.splatgames.parison.server.platform.modules.ui.ShellManifest
 * @see de.splatgames.parison.server.platform.modules.ui.ShellManifests
 */
package de.splatgames.parison.server.platform.modules.ui;
