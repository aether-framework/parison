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
 * Declares release notes: what changed in each release, whom it concerns, where its "Show me" leads, and the areas the
 * changelog groups the changes by.
 *
 * <p>A module declares its releases through {@link ReleaseNotesSpec}, which its
 * {@link de.splatgames.parison.module.api.ModuleSpec} extends; Parison declares its own the same way. Each release is
 * described through a {@link ReleaseSpec} and its entries through {@link ReleaseEntrySpec}. The checked result is
 * {@link ReleaseNotes}, which code outside a module builds with {@link ReleaseNotes#declare}.
 *
 * <p>All types in the package are immutable and thread-safe, except specifications, which are confined to the thread
 * that runs the declaration. {@link ReleaseRecorder} is internal to Parison and not for modules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseNotesSpec
 */
package de.splatgames.parison.module.api.release;
