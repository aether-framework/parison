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
 * Background threads that may touch the database, and how they are stopped.
 *
 * <p>A thread interrupted while it reads or writes a file through a channel closes that channel, and for the embedded
 * database file that breaks the database for every request. Threads that may reach the database are therefore never
 * interrupted: {@link de.splatgames.parison.server.common.concurrent.GracefulStop} stops an executor by letting its
 * running task finish, within a bound, and drops what has not started.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.common.concurrent;
