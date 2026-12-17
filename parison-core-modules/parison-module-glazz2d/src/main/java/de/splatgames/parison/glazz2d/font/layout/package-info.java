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
 * Setting text in a Glazz2D dialog box: {@link de.splatgames.parison.glazz2d.font.layout.UiSettings} reads the box
 * from the game's UI settings, {@link de.splatgames.parison.glazz2d.font.layout.LineBreaker} breaks a text into lines
 * by the language's rules and {@link de.splatgames.parison.glazz2d.font.layout.Kinsoku}, and
 * {@link de.splatgames.parison.glazz2d.font.layout.TextBox} tells whether a text fits.
 *
 * <p>All types in the package are stateless or immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
package de.splatgames.parison.glazz2d.font.layout;
