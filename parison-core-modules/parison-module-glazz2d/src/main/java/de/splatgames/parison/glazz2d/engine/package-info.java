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
 * The engine's data files beside its maps, such as {@code seasons.json} and {@code weather.json}, kept as documents
 * of the module and written back byte for byte.
 *
 * <p>{@link de.splatgames.parison.glazz2d.engine.EngineFile} is one such file, its text as it was read; {@link
 * de.splatgames.parison.glazz2d.engine.EngineFileFormat} is the format "Glazz2D data file" that recognizes the files
 * when a game's folder is brought in and writes them back on export.
 *
 * <p>All types in the package are stateless or immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.glazz2d.engine;
