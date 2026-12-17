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
 * Stored content: the blob store that keeps bytes by their SHA-256, the rows that say what the content is and who uses
 * it, the reading of image headers, and the collector of content nobody uses.
 *
 * <p>{@link de.splatgames.parison.server.content.blob.service.BlobService} is the entry point: it stores content,
 * records its uses and measures what a project uses.
 * {@link de.splatgames.parison.server.content.blob.service.BlobStore} keeps the bytes, on the file system by
 * {@link de.splatgames.parison.server.content.blob.service.FileSystemBlobStore};
 * {@link de.splatgames.parison.server.content.blob.service.media.MediaSniffer} reads what content is without decoding
 * it, and {@link de.splatgames.parison.server.content.blob.service.BlobCollector} removes what nobody uses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.blob.service.BlobService
 */
package de.splatgames.parison.server.content.blob.service;
