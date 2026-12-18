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
 * Checks a module in its own tests the way the server loads it.
 *
 * <p>{@link ModuleTester} checks a module's declaration, runs its integrations against a target the test describes, and
 * defines the module in a class loader without the target's API, as the server does when the target is not installed.
 * The checks throw {@link AssertionError}, so they work with any test framework, and they need nothing beyond the
 * module API. {@link Patience} decides how long a test waits before it gives up.
 *
 * <p>The types of the package are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleTester
 */
package de.splatgames.parison.module.api.testing;
