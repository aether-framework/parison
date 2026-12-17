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

package de.splatgames.parison.server.platform.settings.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request and response bodies of the server settings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ServerSettingsViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private ServerSettingsViews() {
    }

    /**
     * The server settings as the API returns them; never with a secret.
     *
     * @param publicUrl    the address people open the server at, or {@code null} if it is not set
     * @param email        the email server, or {@code null} if none is set up
     * @param localLogin   who may sign in with a password: {@code EVERYONE} or {@code NOT_FOR_PROVIDER_ACCOUNTS}
     * @param secondFactor who must use a second factor
     * @param files        the limits of stored files and images
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ServerSettings", description = "The settings an administrator changes while the server runs.")
    public record Settings(
            @Schema(description = "The address people open the server at, such as https://parison.example.com; "
                    + "links and passkeys depend on it. Absent if not set.", nullable = true)
            @Nullable String publicUrl,
            @Schema(description = "The email server; absent if none is set up, in which case links are only shown "
                    + "to copy.", nullable = true) @Nullable Email email,
            @Schema(description = "Who may sign in with a password. Administrators always keep theirs.",
                    allowableValues = {"EVERYONE", "NOT_FOR_PROVIDER_ACCOUNTS"}) @NotNull String localLogin,
            @Schema(description = "Who must use a second factor.") @NotNull SecondFactor secondFactor,
            @Schema(description = "The limits of stored files and images.") @NotNull FileLimits files) {
    }

    /**
     * The limits of stored files and images.
     *
     * @param maxFileBytes   the most bytes of one file
     * @param maxImagePixels the most pixels of one image, width times height
     * @param maxImageSide   the most pixels of an image's width or height
     * @param maxImageFrames the most frames of one animated image
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FileLimits", description = "The limits every stored file and image is held to. An image is "
            + "checked against them on its header, before any of it is decoded; one file of an archive or of an "
            + "upload of files may be as large as one file.")
    public record FileLimits(
            @Schema(description = "The most bytes of one file; 67108864 (64 MiB) unless changed.",
                    example = "67108864") long maxFileBytes,
            @Schema(description = "The most pixels of one image, width times height; 67108864 (64 Mpx, 8192 x 8192) "
                    + "unless changed.", example = "67108864") long maxImagePixels,
            @Schema(description = "The most pixels of an image's width or height; 16384 unless changed.",
                    example = "16384") int maxImageSide,
            @Schema(description = "The most frames of one animated image; 1000 unless changed.", example = "1000")
            int maxImageFrames) {
    }

    /**
     * The email server; its password is never sent back.
     *
     * @param host        the host name of the SMTP server
     * @param port        the port
     * @param security    how the connection is protected: {@code TLS}, {@code STARTTLS} or {@code NONE}
     * @param username    the login name at the SMTP server, or {@code null} without login
     * @param from        the address emails come from
     * @param passwordSet whether a password is stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "EmailServer", description = "The SMTP server that sends invitations and reset links.")
    public record Email(
            @Schema(description = "The host name of the SMTP server.", example = "smtp.example.com")
            @NotNull String host,
            @Schema(description = "The port.", example = "587") int port,
            @Schema(description = "How the connection is protected.", allowableValues = {"TLS", "STARTTLS", "NONE"})
            @NotNull String security,
            @Schema(description = "The login name at the SMTP server; absent without login.", nullable = true)
            @Nullable String username,
            @Schema(description = "The address emails come from.", example = "parison@example.com")
            @NotNull String from,
            @Schema(description = "Whether a password is stored; the password itself is never returned.")
            boolean passwordSet) {
    }

    /**
     * Who must use a second factor.
     *
     * @param requiredFor      {@code NOBODY}, {@code ADMINISTRATORS} or {@code EVERYONE}
     * @param gracePeriodHours how many hours somebody newly required has to set one up
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SecondFactorPolicy", description = "Who must use a second factor when signing in with a "
            + "password; people who sign in through a provider use the provider's.")
    public record SecondFactor(
            @Schema(description = "Who must use one.", allowableValues = {"NOBODY", "ADMINISTRATORS", "EVERYONE"})
            @NotNull String requiredFor,
            @Schema(description = "How many hours somebody newly required has to set one up.", example = "48")
            long gracePeriodHours) {
    }

    /**
     * A change of the settings; absent values stay as they are.
     *
     * @param publicUrl    the new public address, an empty text to remove it, or {@code null} to keep it
     * @param email        the new email server as a whole, one with an empty host to remove it, or {@code null} to
     *                     keep it
     * @param localLogin   the new local-login policy, or {@code null} to keep it
     * @param secondFactor the new second-factor policy, or {@code null} to keep it
     * @param files        the new limits of stored files and images, or {@code null} to keep them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ChangeServerSettings", description = "Changes the settings; absent values stay as they are.")
    public record Change(
            @Schema(description = "The public address: http(s), a host and an optional port, nothing after it. An "
                    + "empty text removes it.", example = "https://parison.example.com", nullable = true)
            @Nullable String publicUrl,
            @Schema(description = "The email server as a whole; an empty host removes it.", nullable = true)
            @Nullable EmailChange email,
            @Schema(description = "Who may sign in with a password.", allowableValues = {"EVERYONE",
                "NOT_FOR_PROVIDER_ACCOUNTS"}, nullable = true) @Nullable String localLogin,
            @Schema(description = "Who must use a second factor.", nullable = true)
            @Nullable SecondFactorChange secondFactor,
            @Schema(description = "The limits of stored files and images.", nullable = true)
            @Nullable FileLimitsChange files) {
    }

    /**
     * The limits of stored files and images to store; absent values stay as they are.
     *
     * @param maxFileBytes   1048576 (1 MiB) to 1073741824 (1 GiB), or {@code null}
     * @param maxImagePixels 1048576 to 268435456 (256 Mpx), or {@code null}
     * @param maxImageSide   256 to 65535, or {@code null}
     * @param maxImageFrames 1 to 100000, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ChangeFileLimits", description = "The limits of stored files and images; absent values stay. "
            + "Files stored before keep their size; a lower limit applies to what is stored from then on.")
    public record FileLimitsChange(
            @Schema(description = "The most bytes of one file, 1048576 (1 MiB) to 1073741824 (1 GiB).",
                    nullable = true) @Nullable Long maxFileBytes,
            @Schema(description = "The most pixels of one image, 1048576 to 268435456.", nullable = true)
            @Nullable Long maxImagePixels,
            @Schema(description = "The most pixels of an image's width or height, 256 to 65535.", nullable = true)
            @Nullable Integer maxImageSide,
            @Schema(description = "The most frames of one animated image, 1 to 100000.", nullable = true)
            @Nullable Integer maxImageFrames) {
    }

    /**
     * The email server to store.
     *
     * @param host     the host name, or an empty text to remove the email server
     * @param port     the port, or {@code null} for the usual port of {@code security}
     * @param security {@code TLS}, {@code STARTTLS} or {@code NONE}; {@code null} means {@code STARTTLS}
     * @param username the login name, or {@code null} or empty without login
     * @param password the password; {@code null} keeps the stored one, an empty text removes it
     * @param from     the address emails come from
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ChangeEmailServer", description = "The SMTP server to store.")
    public record EmailChange(
            @Schema(description = "The host name; an empty text removes the email server.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String host,
            @Schema(description = "The port, 1 to 65535; absent: 465 for TLS, 587 for STARTTLS, 25 for NONE.",
                    nullable = true) @Nullable Integer port,
            @Schema(description = "How the connection is protected; absent: STARTTLS.", allowableValues = {"TLS",
                "STARTTLS", "NONE"}, nullable = true) @Nullable String security,
            @Schema(description = "The login name; absent or empty without login.", nullable = true)
            @Nullable String username,
            @Schema(description = "The password; absent keeps the stored one, an empty text removes it. It is "
                    + "stored encrypted and never returned.", nullable = true) @Nullable String password,
            @Schema(description = "The address emails come from.", example = "parison@example.com",
                    nullable = true) @Nullable String from) {
    }

    /**
     * The second-factor policy to store; absent values stay as they are.
     *
     * @param requiredFor      {@code NOBODY}, {@code ADMINISTRATORS} or {@code EVERYONE}, or {@code null}
     * @param gracePeriodHours 0 to 720 hours, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ChangeSecondFactorPolicy", description = "Who must use a second factor; absent values stay.")
    public record SecondFactorChange(
            @Schema(description = "Who must use one.", allowableValues = {"NOBODY", "ADMINISTRATORS", "EVERYONE"},
                    nullable = true) @Nullable String requiredFor,
            @Schema(description = "How many hours somebody newly required has to set one up, 0 to 720.",
                    nullable = true) @Nullable Long gracePeriodHours) {
    }
}
