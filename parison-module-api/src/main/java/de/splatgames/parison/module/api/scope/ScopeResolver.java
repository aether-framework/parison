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
package de.splatgames.parison.module.api.scope;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.document.DocumentSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Tells which scope values a change to a document of one type touches, so Parison can hold everyone to the rules on
 * the module's scopes, people and agents alike.
 *
 * <p>A document type declares its resolver with {@link DocumentSpec#scopes(ScopeResolver)}. The glossary module reads
 * the language from the path of a translation, and reports a change to a whole term, or to all its translations at
 * once, as touching every language:
 * {@snippet lang=java id=resolveScope :
 * final ScopeResolver languages = target -> {
 *     if (!(target instanceof final ScopeTarget.Leaf leaf)) {
 *         return ScopeTouch.none();
 *     }
 *     final List<DocumentPath.Segment> segments = leaf.path().segments();
 *     if (segments.size() >= 4 && segments.get(2).name().equals("translations")) {
 *         return ScopeTouch.of(GlossaryApi.LANGUAGE, segments.get(3).name());
 *     }
 *     if (segments.size() <= 2 || segments.get(2).name().equals("translations")) {
 *         return ScopeTouch.all(GlossaryApi.LANGUAGE);
 *     }
 *     return ScopeTouch.none();
 * };
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Parison asks for every value a save, a live operation, a tool or an accepted suggestion changes, and refuses
 *       the change when a touched value is outside the changer's rules. A resolver that misses a value lets a narrowed
 *       person change it; {@link de.splatgames.parison.module.api.testing.ScopeRun#assertEveryLeafResolved} finds
 *       such gaps in a test.</li>
 *   <li>A change above scoped values, such as removing a whole entry with all its languages, reaches every value
 *       below it. The resolver sees only the target, never the content, so it reports {@link ScopeTouch#all(ScopeRef)}:
 *       only people the project does not narrow on the scope may make such a change.
 *       {@link ScopeTouch#none()} means the opposite, a change no scope rule stops, such as renaming the document's
 *       own title.</li>
 *   <li>The resolver reports only scopes its module declares with {@link ModuleSpec#scope(ScopeRef)}.</li>
 *   <li>The resolver sees only the target, never the content, and is quick and free of side effects.</li>
 *   <li>A resolver that throws, or returns {@code null}, is reported against the module, and the change counts as
 *       touching every scope of the module as a whole: people narrowed on a scope cannot make it, the others
 *       can.</li>
 * </ul>
 *
 * <p>The resolver is called from any thread and must be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScopeRef
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface ScopeResolver {

    /**
     * Reports the scope values a change touches.
     *
     * @param target the place of the change
     * @return the touched values; {@link ScopeTouch#none()} if none
     */
    @NotNull
    ScopeTouch touched(@NotNull final ScopeTarget target);
}
