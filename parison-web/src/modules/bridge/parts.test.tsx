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

import { cleanup, render, screen } from "@testing-library/react";
import { Info } from "lucide-react";
import { afterEach, describe, expect, it } from "vitest";

import { LiveText, NoticeStrip } from "@/modules/bridge/parts";

afterEach(() => {
  cleanup();
});

describe("live regions", () => {
  it("hold their text once mounted", () => {
    render(<LiveText text="Saved" />);
    expect(screen.getByRole("status").textContent).toBe("Saved");
  });

  it("keep the last text while the text is null, and change only for new text", () => {
    const { rerender } = render(<LiveText text="Saved" />);
    const region = screen.getByRole("status");
    rerender(<LiveText text={null} />);
    expect(region.textContent).toBe("Saved");
    rerender(<LiveText text="Not saved" />);
    expect(region.textContent).toBe("Not saved");
  });

  it("let a live notice announce its message through its own region", () => {
    render(
      <NoticeStrip icon={Info} live>
        Another tab is editing <strong>this</strong> document.
      </NoticeStrip>,
    );
    expect(screen.getByRole("status").textContent).toBe("Another tab is editing this document.");
  });

  it("are left out of a notice that is not live", () => {
    render(<NoticeStrip icon={Info}>Development mode</NoticeStrip>);
    expect(screen.queryByRole("status")).toBeNull();
  });
});
