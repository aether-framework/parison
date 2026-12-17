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

package de.splatgames.parison.cutscene.export;

import de.splatgames.parison.module.api.check.Problem;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * The conscious yes to a scene that flashes: a short token made of where it flashes and how often, so a yes given
 * once is asked again as soon as the numbers change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FlashingConsent {

    /**
     * The codes of the check that are about flashing.
     */
    @NotNull
    private static final Set<String> FLASHING = Set.of("flashing", "red-flashing");

    /**
     * How many hex digits a token has.
     */
    private static final int LENGTH = 16;

    /**
     * Not instantiable.
     */
    private FlashingConsent() {
    }

    /**
     * Returns the token a yes to the flashing of a scene must carry. It holds for this scene only, so a yes given to
     * one scene never lets another scene with the same flashing through.
     *
     * @param scene the id of the scene's document
     * @param found what the check found, in any order
     * @return the token; empty if nothing flashes
     */
    @NotNull
    static Optional<String> token(@NotNull final String scene, @NotNull final List<Problem> found) {
        final List<String> flashes = found.stream().filter(problem -> FLASHING.contains(problem.code()))
                .map(problem -> problem.code() + " " + problem.place().path() + " " + problem.messageIn("en"))
                .sorted().toList();
        if (flashes.isEmpty()) {
            return Optional.empty();
        }
        try {
            final byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((scene + "\n" + String.join("\n", flashes)).getBytes(StandardCharsets.UTF_8));
            return Optional.of(HexFormat.of().formatHex(digest).substring(0, LENGTH));
        } catch (final NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is part of every Java runtime", missing);
        }
    }
}
