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
 * Measures how far documents are and what is left to do in them: progress as facets, and open work as named queues with
 * counts.
 *
 * <p>A document type reports its progress as {@link ProgressFacet}s and its open work as {@link WorkCount}s of the
 * {@link WorkQueue}s it declares, optionally within a {@link WorkScope}; both are declared on its
 * {@link de.splatgames.parison.module.api.document.DocumentSpec}. Every module's progress shares the words of
 * {@link ProgressState}.
 *
 * <p>All types in the package are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.module.api.document.DocumentSpec#progress(java.util.function.Function)
 */
package de.splatgames.parison.module.api.work;
