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
 * The API of the Translation module for other modules: its extension points, its services and the types they pass.
 *
 * <p>The package holds interfaces, records, enums and the constants of
 * {@link TranslationApi}, nothing that runs. The Translation module packs it into its own jar, declares its points and
 * publishes its services; a module that contributes or reads compiles against the artifact
 * {@code parison-module-translation-api} with {@code provided} scope, refers to the package only from code that runs
 * when Translation is there, such as the classes of its integration, and never bundles it, or the server refuses its
 * jar.
 *
 * <p>Today there is one point, {@link TranslationApi#EXPORT_COLUMNS}: columns that other modules add to the CSV export
 * of translation tables; and one service, {@link TranslationApi#STRINGS}: a key's source text and the state of its
 * translations, as {@link TranslationStrings} describes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationApi
 */
package de.splatgames.parison.translation.api;
