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

package de.splatgames.parison.server.content.comment.service;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The bounds of the comments on one document, under {@code parison.comments}.
 *
 * <p>Every list of a document's comments reads all of them at once, so the number of comments and the text they hold
 * are bounded per document: 20,000 comments, and 16,000,000 characters of texts and anchors together, by default.
 * A comment's text is at most 10,000 characters and its anchor 256 KiB, so the second bound is the one that holds a
 * document whose comments carry long texts or large regions. An image attached to a comment is at most 8 MB by
 * default, and never more than the server's limit for any file.
 *
 * @param maxPerDocument       the most comments one document keeps, replies and deleted first comments included
 * @param maxTextPerDocument   the most characters the texts and anchors of one document's comments hold together
 * @param maxAttachmentSize    the largest image attached to a comment
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ConfigurationProperties(prefix = "parison.comments")
public record CommentProperties(@DefaultValue("20000") int maxPerDocument,
                                @DefaultValue("16000000") long maxTextPerDocument,
                                @NotNull @DefaultValue("8MB") DataSize maxAttachmentSize) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code maxAttachmentSize} is {@code null}
     * @throws IllegalArgumentException if a bound is not positive
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CommentProperties {
        Objects.requireNonNull(maxAttachmentSize, "maxAttachmentSize");
        if (maxPerDocument <= 0 || maxTextPerDocument <= 0 || maxAttachmentSize.toBytes() <= 0) {
            throw new IllegalArgumentException("The bounds under parison.comments must be positive; they are "
                    + maxPerDocument + " comments, " + maxTextPerDocument + " characters and " + maxAttachmentSize);
        }
    }
}
