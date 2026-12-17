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
 * The World module's agent tools: reading the world's calendar, declarations and the situation at the start of a day,
 * and replacing the declared flags and variables.
 *
 * <p>The tools read the world document only when the host hands it to them, so a caller who may not read it gets a
 * refusal and nothing of it. Changes are edits the host applies like a person's save.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.world.agent;
