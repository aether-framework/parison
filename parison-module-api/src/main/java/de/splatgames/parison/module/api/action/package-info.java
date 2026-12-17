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
 * Module actions: typed server code of a module that the module's own browser code calls, checked like an agent's
 * tool.
 *
 * <p>A module names an action with an {@link de.splatgames.parison.module.api.action.ActionRef}, writes its code as an
 * {@link de.splatgames.parison.module.api.action.ActionProvider} and declares it with
 * {@link de.splatgames.parison.module.api.ModuleSpec#action}. The browser calls it through the module SDK with the
 * same reference's id and version. An action reads through its
 * {@link de.splatgames.parison.module.api.action.ActionCall} and returns edits the host applies under the person's
 * rights, all or none; it can run other actions inside the same call with
 * {@link de.splatgames.parison.module.api.action.Actions}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.module.api.action;
