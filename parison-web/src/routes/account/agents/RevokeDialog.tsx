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
 * The question before an agent is revoked, with its two follow-ups, both left unticked.
 *
 * @packageDocumentation
 */

import { Button, Dialog, ErrorMessage } from "@parison/ui";
import { useId, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { revokeAgent, type Agent, type Revoked } from "@/api/agents";
import { TickRow } from "@/routes/account/agents/parts";

/**
 * The properties of {@link RevokeDialog}.
 */
export interface RevokeDialogProps {
  /** The agent to revoke, or `null` while the dialog is closed. */
  readonly agent: Agent | null;
  /** Called when the person leaves without revoking. */
  readonly onCancel: () => void;
  /** Called with what revoking did and the follow-ups the person ticked. */
  readonly onRevoked: (result: Revoked, asked: { undo: boolean; rejectSuggestions: boolean }) => void;
}

/**
 * Asks before an agent is revoked.
 *
 * @remarks
 * Revoking alone stops the agent and keeps everything it did. The two follow-ups are the person's choice and start
 * unticked: undoing everything it did where nobody built on it since, and rejecting its open suggestions. The
 * second names how many suggestions wait for a decision, so the person knows what the tick takes; with none it says so
 * and cannot be ticked, since it would do nothing. The dialog starts on Cancel, since revoking cannot be taken back.
 *
 * @param props - the agent and what leaving and revoking do
 * @returns the dialog
 */
export function RevokeDialog({ agent, onCancel, onRevoked }: RevokeDialogProps): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [undo, setUndo] = useState(false);
  const [reject, setReject] = useState(false);
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [shown, setShown] = useState<string | null>(null);
  if ((agent?.id ?? null) !== shown) {
    // A new question starts with both follow-ups unticked and no old failure.
    setShown(agent?.id ?? null);
    setUndo(false);
    setReject(false);
    setFailure(null);
  }
  const open = agent?.openSuggestions;
  const cancel = (): void => {
    if (!running) {
      onCancel();
    }
  };
  const revoke = (): void => {
    if (agent === null) {
      return;
    }
    setRunning(true);
    setFailure(null);
    const asked = { undo, rejectSuggestions: reject && open !== 0 };
    revokeAgent(agent.id, asked)
      .then((result) => onRevoked(result, asked), setFailure)
      .finally(() => setRunning(false));
  };
  return (
    <Dialog open={agent !== null} onOpenChange={(open) => (open ? undefined : cancel())}
      title={t("agents.revoke.title", { name: agent?.name ?? "" })} description={t("agents.revoke.consequence")}
      initialFocus={() => document.getElementById(`${id}-cancel`)}
      footer={(
        <>
          <Button id={`${id}-cancel`} variant="secondary" disabled={running} onClick={cancel}>{t("agents.revoke.cancel")}</Button>
          <Button variant="destructive" aria-busy={running} disabled={running} onClick={revoke}>{t("agents.revoke.confirm")}</Button>
        </>
      )}>
      <fieldset className="flex flex-col gap-3">
        <legend className="mb-2 text-ui font-medium">{t("agents.revoke.followUps")}</legend>
        <TickRow id={`${id}-undo`} label={t("agents.revoke.undo")} checked={undo} disabled={running} onChange={setUndo} />
        <TickRow id={`${id}-reject`} label={t("agents.revoke.reject")}
          {...(open === undefined ? {} : { hint: open === 0 ? t("agents.revoke.noSuggestions") : t("agents.revoke.openSuggestions", { count: open }) })}
          checked={reject && open !== 0} disabled={running || open === 0} onChange={setReject} />
      </fieldset>
      {failure === null ? null : <div className="mt-3"><ErrorMessage error={failure} /></div>}
    </Dialog>
  );
}
