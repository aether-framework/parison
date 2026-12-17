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
 * A QR code drawn as one SVG path, for a phone to scan from the screen.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import { useMemo, type ReactElement } from "react";

import { encodeQr, QR_QUIET_ZONE, qrPath, type QrCode as EncodedQr } from "@/lib/qr";

/** The ink of the dark modules: the day foreground, fixed, because the plate stays white in both themes. */
const INK = "#12161d";

/**
 * Encodes a text as a QR code, or tells that it does not fit.
 *
 * @param text - the text
 * @returns the code, or `null` when the text is too long for the encoder
 * @throws Error for any failure other than a text that does not fit
 */
export function qrCodeOf(text: string): EncodedQr | null {
  try {
    return encodeQr(text);
  } catch (reason) {
    if (reason instanceof RangeError) {
      return null;
    }
    throw reason;
  }
}

/**
 * The properties of {@link QrCode}.
 */
export interface QrCodeProps {
  /** The text the code carries, such as an `otpauth://` link. */
  readonly text: string;
  /** What the code is, for assistive technology, already translated. */
  readonly label: string;
  /**
   * The side of one module in CSS pixels; whole pixels keep every edge sharp.
   *
   * @defaultValue 4
   */
  readonly moduleSize?: number;
  /** Extra classes for the image. */
  readonly className?: string;
}

/**
 * A QR code: dark modules on a white plate with the quiet zone a scanner needs around them.
 *
 * @remarks
 * The plate is white in the dark theme too, since phone cameras read dark on light far more reliably than the
 * reverse. The image is sized in whole pixels per module and drawn with crisp edges, so no module blurs into its
 * neighbor. The text is encoded once per value. A text too long for a QR code draws nothing; the caller shows it
 * another way (see {@link qrCodeOf}).
 *
 * @param props - the text, the label and the module size
 * @returns the image, or nothing when the text does not fit
 */
export function QrCode({ text, label, moduleSize = 4, className }: QrCodeProps): ReactElement | null {
  const code = useMemo(() => qrCodeOf(text), [text]);
  if (code === null) {
    return null;
  }
  const side = code.size + 2 * QR_QUIET_ZONE;
  const pixels = side * moduleSize;
  return (
    <svg
      role="img"
      aria-label={label}
      viewBox={`0 0 ${String(side)} ${String(side)}`}
      width={pixels}
      height={pixels}
      shapeRendering="crispEdges"
      className={cn("block shrink-0 rounded-[8px]", className)}
    >
      <rect width={side} height={side} fill="#ffffff" />
      <path d={qrPath(code)} fill={INK} />
    </svg>
  );
}
