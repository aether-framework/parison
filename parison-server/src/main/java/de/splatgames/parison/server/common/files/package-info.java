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
 * The server's own place on disk: the data directory and the temporary files that uploads, archive imports and
 * exports stream through instead of holding them in memory.
 *
 * <p>{@link de.splatgames.parison.server.common.files.DataDirectory} names the directory;
 * {@link de.splatgames.parison.server.common.files.TemporaryFiles} creates files below it, removes them when their
 * {@link de.splatgames.parison.server.common.files.TemporaryFile} is closed, and sweeps away what a crash left behind
 * when the server starts. {@link de.splatgames.parison.server.common.files.UploadConfiguration} points the servlet
 * container's multipart spool at the same place.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.common.files.TemporaryFiles
 */
package de.splatgames.parison.server.common.files;
