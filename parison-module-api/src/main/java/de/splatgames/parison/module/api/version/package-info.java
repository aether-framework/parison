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
 * Provides semantic versions and version ranges for modules and their dependencies.
 *
 * <p>A module has a {@link SemanticVersion} and states with {@link VersionRange}s which host API and which versions of
 * other modules it needs. These versions describe code; the versions of stored data are Aether Datafixers
 * {@code DataVersion}s and are independent of them.
 *
 * <p>All types in the package are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SemanticVersion
 * @see VersionRange
 */
package de.splatgames.parison.module.api.version;
