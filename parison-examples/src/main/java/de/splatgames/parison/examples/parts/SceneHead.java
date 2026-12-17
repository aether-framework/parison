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

package de.splatgames.parison.examples.parts;

import org.jetbrains.annotations.NotNull;

/**
 * The head of the example scene: its title and its size in cells.
 *
 * @param title  the scene's title
 * @param width  the columns of the scene
 * @param height the rows of the scene
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SceneHead(@NotNull String title, int width, int height) {
}
