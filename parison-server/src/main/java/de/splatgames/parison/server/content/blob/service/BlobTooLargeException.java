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

package de.splatgames.parison.server.content.blob.service;

import java.io.IOException;

/**
 * Signals that content given to {@link BlobStore#stage} has more bytes than the limit; nothing of it was kept.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BlobTooLargeException extends IOException {

    /**
     * The serialization version.
     */
    private static final long serialVersionUID = 1L;

    /**
     * The limit the content exceeded.
     */
    private final long maxBytes;

    /**
     * Creates the exception.
     *
     * @param maxBytes the limit the content exceeded
     */
    public BlobTooLargeException(final long maxBytes) {
        super("The content is larger than " + maxBytes + " bytes");
        this.maxBytes = maxBytes;
    }

    /**
     * Returns the limit the content exceeded.
     *
     * @return the most bytes the content could have had
     */
    public long maxBytes() {
        return this.maxBytes;
    }
}
