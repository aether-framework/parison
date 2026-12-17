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


package de.splatgames.parison.cutscene.agent;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * The version of a scene an agent read: a short fingerprint of everything the scene holds. A tool that changes a scene
 * takes the version it read and refuses when the scene has another one now, so a change made meanwhile by a person or
 * another agent is never overwritten.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneVersions {

    /**
     * Not instantiable.
     */
    private SceneVersions() {
    }

    /**
     * Returns the version of a scene.
     *
     * @param scene the scene
     * @return sixteen hexadecimal characters; the same scene always has the same
     */
    @NotNull
    static String of(@NotNull final Scene scene) {
        try {
            final byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(encode(Scene.CODEC, scene).toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 8);
        } catch (final NoSuchAlgorithmException missing) {
            throw new IllegalStateException("Every Java platform has SHA-256", missing);
        }
    }

    /**
     * Writes a value as data.
     *
     * @param codec the codec
     * @param value the value
     * @param <T>   the type of the value
     * @return the data
     */
    @NotNull
    static <T> JsonNode encode(@NotNull final Codec<T> codec, @NotNull final T value) {
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).result()
                .orElseThrow(() -> new IllegalStateException("A scene that was read can be written again"));
    }
}
