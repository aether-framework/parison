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
 * What stored content is and how it looks small: reading media types, image sizes and frame counts from the bytes, and
 * the previews of stored images.
 *
 * <p>{@link de.splatgames.parison.server.content.blob.service.media.MediaSniffer} tells what content is from its bytes
 * and an image's header, without decoding it, and answers with a
 * {@link de.splatgames.parison.server.content.blob.service.media.MediaInfo}.
 * {@link de.splatgames.parison.server.content.blob.service.media.ImagePreviews} makes small previews of stored images
 * on first request, reading the content straight from the store's channel, and keeps them in the
 * {@link de.splatgames.parison.server.content.blob.service.media.PreviewStore} beside the content, keyed by its hash
 * and the preview's size.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.blob.service.media.MediaSniffer
 * @see de.splatgames.parison.server.content.blob.service.media.ImagePreviews
 */
package de.splatgames.parison.server.content.blob.service.media;
