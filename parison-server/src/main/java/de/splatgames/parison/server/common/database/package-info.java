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
 * Keeps the server working when its embedded database file stops working under it.
 *
 * <p>When the embedded H2 store fails (a channel to its file was closed, a write failed), H2 closes the store, but
 * every connection already open keeps the broken database alive in the process: new connections join it, and every
 * request fails until the server restarts.
 * {@link de.splatgames.parison.server.common.database.BrokenDatabaseGuard} hands the connection pool of an H2 file
 * database a {@link de.splatgames.parison.server.common.database.BrokenDatabaseEviction}, which recognizes such a
 * failure, says so clearly in the log, and has the pool close all its connections, so the next request opens the
 * database file afresh. Nothing is written or repaired: reopening reads only what H2 wrote to the file, so changes
 * committed in the last moment before the failure can be missing.
 *
 * <p>That is the second line of defense. The first is the server's own database URL, which opens the file through H2's
 * {@code async:} file system: it reads and writes on threads of its own, so a request or module thread that is
 * interrupted in the database cannot close the file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.common.database;
