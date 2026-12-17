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
 * Checks: module code that finds what is wrong in a project's data and reports it to one problems list per project,
 * with a fix a person can apply where the module knows one.
 *
 * <p>A {@link de.splatgames.parison.module.api.check.DocumentCheck} looks at one document of a type, a
 * {@link de.splatgames.parison.module.api.check.ProjectCheck} at the project as a whole. Both report
 * {@link de.splatgames.parison.module.api.check.Problem}s through their
 * {@link de.splatgames.parison.module.api.check.CheckContext}; a problem names its
 * {@link de.splatgames.parison.module.api.check.Place} and may carry
 * {@link de.splatgames.parison.module.api.check.Fix}es, each an action of the module. Broken references are found by
 * the core for every module, so a module checks only its own rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.module.api.check;
