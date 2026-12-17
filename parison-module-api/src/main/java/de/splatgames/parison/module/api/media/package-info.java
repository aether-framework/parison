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
 * Declares the pictures and videos a module ships in its jar: screenshots and clips of its interface, frames that walk
 * through a gesture, and illustrations with optional scenes.
 *
 * <p>Screenshots, clips and frames are declared through
 * {@link de.splatgames.parison.module.api.release.ReleaseNotesSpec}, which a module's
 * {@link de.splatgames.parison.module.api.ModuleSpec} extends, so release notes can show them; illustrations through
 * {@link de.splatgames.parison.module.api.ModuleSpec#illustration(String)}. Each declaration is checked into a
 * definition, such as {@link ScreenshotDefinition}; {@link Screenshot}, {@link Clip} and {@link Illustration} check the
 * files themselves, as the server does when it reads a module's jar.
 *
 * <p>All types in the package are immutable and thread-safe, except specifications, which are confined to the thread
 * that runs the declaration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScreenshotSpec
 * @see IllustrationSpec
 */
package de.splatgames.parison.module.api.media;
