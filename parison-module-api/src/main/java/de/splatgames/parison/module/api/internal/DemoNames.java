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

package de.splatgames.parison.module.api.internal;

import java.util.List;
import java.util.regex.Pattern;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Checks the names of live demos that activities and release entries name.
 *
 * <p>A demo is browser code: a module contributes it to the shell's slot {@code shell/demo@1}, and the Java side only
 * names it. So only the form is checked here, by the rule of a contribution id, and that a declaration names at most
 * one demo.
 *
 * <p>The class is thread-safe. It is internal to Parison and not for modules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DemoNames {

    /**
     * The form of a demo name: a lower-case letter, then up to 47 lower-case letters, digits or hyphens.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9-]{0,47}");

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private DemoNames() {
    }

    /**
     * Checks the demo names a declaration recorded.
     *
     * @param subject  what declared them, such as {@code Activity paint-maps}, for the problems
     * @param names    the recorded names, in order
     * @param problems receives a problem for more than one name or a name of the wrong form
     * @return the one valid name, or {@code null} when none was recorded or it breaks a rule
     */
    @Nullable
    public static String check(@NotNull final String subject, @NotNull final List<String> names,
                               @NotNull final List<String> problems) {
        if (names.isEmpty()) {
            return null;
        }
        if (names.size() > 1) {
            problems.add(subject + " names " + names.size() + " demos; name one");
            return null;
        }
        final String name = names.getFirst();
        if (!NAME.matcher(name).matches()) {
            problems.add(subject + " names the demo \"" + name + "\"; a demo's name is a lower-case letter, then up "
                    + "to 47 lower-case letters, digits or hyphens, as its contribution id in shell/demo@1");
            return null;
        }
        return name;
    }
}
