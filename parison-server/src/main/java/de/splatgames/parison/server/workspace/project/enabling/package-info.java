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
 * Turning a module on in a project, with everything that comes along: the modules it needs that are still off, and
 * the documents the project holds once.
 *
 * <p>{@link de.splatgames.parison.server.workspace.project.enabling.ModuleEnabling} first describes what turning a
 * module on would do, as an {@link de.splatgames.parison.server.workspace.project.enabling.EnablePlan}, so the
 * person can read it before agreeing, and then does exactly that in one transaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.workspace.project.enabling.ModuleEnabling
 */
package de.splatgames.parison.server.workspace.project.enabling;
