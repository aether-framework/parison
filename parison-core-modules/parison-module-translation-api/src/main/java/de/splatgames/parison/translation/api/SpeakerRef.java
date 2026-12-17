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
package de.splatgames.parison.translation.api;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A reference from a string of a translation table to the document that speaks it, such as a character, instead of
 * a speaker name typed in.
 *
 * <p>An entry of a translation table keeps both: the reference and the speaker's name as text. The name is what
 * exports, CSV files and translators see when no module tells a better one, and it stays when the referenced document
 * is deleted or the module that defines it is turned off, so no line ever loses who says it. A module that defines
 * documents that speak contributes a {@link de.splatgames.parison.translation.api.speaker.SpeakerSource} to
 * {@link TranslationApi#SPEAKERS} to show their current name and portrait.
 *
 * <p>The {@link #CODEC} is marked with {@link TranslationApi#SPEAKER_KIND}, so the core indexes every stored
 * reference with the speaker document's id as its target: "Used in" on a character lists the strings it speaks. The
 * document itself is a {@link DocumentRef} with the core's own mark, so an archive import that gives the speaker a
 * new id points the reference at it.
 *
 * <h2>Stored form</h2>
 * <pre>{@code
 * {"speaker": {"document": "<speaker document id>"}}
 * }</pre>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param speaker the document that speaks the string
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationApi#SPEAKER_KIND
 */
public record SpeakerRef(@NotNull DocumentRef speaker) {

    /**
     * The codec, marked with {@link TranslationApi#SPEAKER_KIND} and the speaker document's id as the target.
     */
    @NotNull
    public static final Codec<SpeakerRef> CODEC = TranslationApi.SPEAKER_KIND.codec(
            RecordCodecs.derive(SpeakerRef.class), SpeakerRef::target);

    /**
     * Validates the component.
     *
     * @throws NullPointerException if {@code speaker} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SpeakerRef {
        Objects.requireNonNull(speaker, "speaker");
    }

    /**
     * Returns a reference to the document with an id.
     *
     * @param documentId the speaker document's id
     * @return the reference
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static SpeakerRef of(@NotNull final String documentId) {
        return new SpeakerRef(DocumentRef.of(Objects.requireNonNull(documentId, "documentId")));
    }

    /**
     * Returns the target id the reference index keeps: the speaker document's id.
     *
     * @return the document id
     */
    @NotNull
    @Contract(pure = true)
    public String target() {
        return this.speaker.id();
    }

    /**
     * Writes the target.
     *
     * @return the speaker document's id
     */
    @NotNull
    @Override
    public String toString() {
        return this.target();
    }
}
