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
 * The pane of legal links in the corner of the sign-in, join and reset screens.
 *
 * @packageDocumentation
 */

import { cn, PrismPane } from "@parison/ui";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { getLegalOverview, legalKeys } from "@/api/legal";
import { useResource } from "@/data/resource";
import { useMediaQuery } from "@/editor/hooks";

/**
 * The window width from which the pane lies beside the card, the same as in the classes below: from there on a long
 * German word such as "Auftragsverarbeitungsvertrag" fits into the room beside the card in one piece.
 */
const BESIDE_THE_CARD = "(min-width: 70rem)";

/** The most documents that stand side by side; more are listed one below the other, which leaves no ragged gaps. */
const MOST_IN_A_ROW = 2;

/**
 * The place of the pane. In a narrow window it follows the form: its first row lies in the corner of the space the
 * frame keeps free under the card, and further rows lengthen the page downward, so the card never moves. In a wide
 * window it lies in the corner of the frame and grows up and to the left, no wider than the room beside the card: half
 * the window without half the card (13rem), the tile behind it, a clear gap and the inset of the corner (74px).
 */
const PLACE = "relative z-10 mr-4 mb-4 ml-auto -mt-[calc(3.5rem+2px)] w-fit max-w-[calc(100%-2rem)] rounded-[14px] "
  + "sm:mr-8 sm:mb-8 sm:-mt-[calc(4.5rem+2px)] sm:max-w-[calc(100%-4rem)] "
  + "min-[70rem]:absolute min-[70rem]:right-8 min-[70rem]:bottom-8 min-[70rem]:m-0 "
  + "min-[70rem]:max-w-[min(36rem,calc(50%-13rem-74px))]";

/** The style of one link: the language menu's height, type and weight, so the two panes read as a pair. */
const LINK = "flex min-h-10 items-center rounded-[13px] px-4 py-1.5 text-sm leading-5 font-medium text-foreground outline-none "
  + "hyphens-auto wrap-anywhere transition-colors hover:bg-foreground/5 focus-visible:ring-2 focus-visible:ring-ring";

/**
 * The legal links of the sign-in, join and reset screens, on a prism pane of their own: the counterpart of the
 * language menu in the opposite corner. Always "Legal information", and beside it every document of the server that
 * can be read without signing in.
 *
 * @remarks
 * Render it after the form, as a direct child of the screen's frame. While the documents load, or when they cannot be
 * loaded, the pane holds the first link alone. That link keeps its place when the documents arrive: it stands first
 * where the pane grows downward and last where it grows out of the corner, in the document as on the screen, so the
 * focus moves the way the eye does.
 *
 * @returns the pane of links
 */
export function LegalLinks(): ReactElement {
  const { t, i18n } = useTranslation();
  const overview = useResource(legalKeys.overview(i18n.language), () => getLegalOverview(i18n.language));
  const besideTheCard = useMediaQuery(BESIDE_THE_CARD);
  const documents = overview.status === "ready" ? overview.data.documents.filter((document) => document.publicReading) : [];
  const information = <li key="/legal"><Link to="/legal" className={LINK}>{t("legal.title")}</Link></li>;
  return (
    <PrismPane as="nav" aria-label={t("legal.title")} className={PLACE}>
      <ul className={cn("flex flex-col items-end text-right", documents.length <= MOST_IN_A_ROW && "min-[70rem]:flex-row min-[70rem]:flex-wrap min-[70rem]:justify-end")}>
        {besideTheCard ? null : information}
        {documents.map((document) => (
          <li key={document.slug}>
            <Link to={`/legal/d/${encodeURIComponent(document.slug)}`} lang={document.language} className={LINK}>{document.title}</Link>
          </li>
        ))}
        {besideTheCard ? information : null}
      </ul>
    </PrismPane>
  );
}
