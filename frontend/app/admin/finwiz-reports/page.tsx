"use client";

import { useEffect, useState } from "react";
import { authenticatedRequest } from "../../campus/client";
import { reportReasons } from "../../finwiz/ReportAnswer";
import shell from "../../learn/learn.module.css";
import styles from "../../components/LearnerExperience.module.css";

interface Report {
  id: string;
  answer: string;
  reason: keyof typeof reportReasons;
  createdAt: string;
}

export default function FinwizReportsPage() {
  const [reports, setReports] = useState<Report[] | null>(null);
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  async function load() {
    setReports(await authenticatedRequest<Report[]>("finwiz/admin/reports"));
  }

  async function run(action: () => Promise<void>) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await action();
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not update reports.");
    } finally {
      setBusy(false);
    }
  }

  useEffect(() => { void run(load); }, []);

  return <main className={shell.shell} id="main-content" aria-busy={busy}>
    <header><a href="/settings">Account settings</a><h1>Finwiz reports</h1></header>
    <button type="button" className={styles.secondary} disabled={busy} onClick={() => void run(load)}>Refresh reports</button>
    {error && <p role="alert" className={styles.error}>{error}</p>}
    {notice && <p role="status">{notice}</p>}
    {busy && <p role="status">Loading reports…</p>}
    {reports?.length === 0 && <p>No reports awaiting review.</p>}
    {reports?.map(report => <article key={report.id} className={styles.card}>
      <h2>{reportReasons[report.reason]}</h2>
      <time dateTime={report.createdAt}>{new Date(report.createdAt).toLocaleString()}</time>
      <details>
        <summary>View reported answer</summary>
        <p style={{ whiteSpace: "pre-wrap", overflowWrap: "anywhere" }}>{report.answer}</p>
        <button className={styles.secondary} type="button" disabled={busy} onClick={() => void run(async () => {
          await authenticatedRequest(`finwiz/admin/reports/${report.id}/review`, { method: "POST" });
          setReports(current => current?.filter(item => item.id !== report.id) ?? null);
          await load();
          setNotice("Report marked as reviewed.");
        })}>Mark reviewed</button>
      </details>
    </article>)}
  </main>;
}
