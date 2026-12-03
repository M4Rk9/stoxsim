"use client";

import { useId, useState } from "react";
import { authenticatedRequest } from "../campus/client";

export const reportReasons = {
  HARMFUL: "Harmful or offensive",
  MISLEADING: "Misleading information",
  OTHER: "Other",
} as const;

export default function ReportAnswer({ receipt, answer }: { receipt?: string | null; answer: string }) {
  const reasonId = useId();
  const [open, setOpen] = useState(false);
  const [reason, setReason] = useState<keyof typeof reportReasons>("HARMFUL");
  const [busy, setBusy] = useState(false);
  const [sent, setSent] = useState(false);
  const [error, setError] = useState("");

  if (!receipt) return null;
  if (sent) return <p role="status">Answer reported. Thank you.</p>;

  async function submit() {
    setBusy(true);
    setError("");
    try {
      await authenticatedRequest("finwiz/reports", {
        method: "POST",
        body: JSON.stringify({ receipt, answer, reason }),
      });
      setSent(true);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not send the report. Try again.");
    } finally {
      setBusy(false);
    }
  }

  if (!open) return <button type="button" className="btn btn-ghost" onClick={() => setOpen(true)}>Report answer</button>;
  return <fieldset disabled={busy}>
    <legend>Report this Finwiz answer</legend>
    <p>This sends the answer and your selected reason for review.</p>
    <label htmlFor={reasonId}>Reason</label>{" "}
    <select id={reasonId} value={reason} onChange={event => setReason(event.target.value as keyof typeof reportReasons)}>
      {Object.entries(reportReasons).map(([id, label]) => <option key={id} value={id}>{label}</option>)}
    </select>
    <div>
      <button className="btn" type="button" onClick={() => void submit()}>{busy ? "Sending…" : "Send report"}</button>
      <button className="btn btn-ghost" type="button" onClick={() => { setOpen(false); setError(""); }}>Cancel</button>
    </div>
    {error && <p role="alert">{error}</p>}
  </fieldset>;
}
