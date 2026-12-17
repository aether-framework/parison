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
 * Development mode: module UIs served from local build folders, so a module author sees a rebuilt UI without packaging
 * a jar.
 *
 * <p>{@link de.splatgames.parison.server.platform.modules.dev.ModuleDevUi} reads the configured folders, checks every
 * rebuild as a {@link de.splatgames.parison.server.platform.modules.ui.UiBundle} and serves it in place of the jar's
 * UI; the shell learns of rebuilds from {@code GET /dev/modules/events}. Outside development mode it serves nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.modules.dev.ModuleDevUi
 */
package de.splatgames.parison.server.platform.modules.dev;
