"use client";
import { useEffect, useState } from "react";
import { authenticatedRequest } from "../../campus/client";
import styles from "./derivatives.module.css";
type Fill = { id: string; symbol: string; action: string; lots: number; price: number; realizedPnl: number; filledAt: string };
type Report = { realizedPnl: number; days: { date: string; realizedPnl: number; fills: number }[] };
const today = () => new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata", year: "numeric", month: "2-digit", day: "2-digit" }).format(new Date());
export default function Reports() {
  const [from, setFrom] = useState(() => today().slice(0, 8) + "01");
  const [to, setTo] = useState(today);
  const [page, setPage] = useState(0);
  const [history, setHistory] = useState<{ items: Fill[]; total: number }>();
  const [report, setReport] = useState<Report>();
  const [error, setError] = useState("");
  const [revision, refresh] = useState(0);
  useEffect(() => {
    const controller = new AbortController(); setError(""); setHistory(undefined); setReport(undefined);
    const query = new URLSearchParams({ from, to });
    Promise.all([authenticatedRequest<{ items: Fill[]; total: number }>(`derivatives/history?${query}&page=${page}`, { signal: controller.signal }), authenticatedRequest<Report>(`derivatives/pnl?${query}`, { signal: controller.signal })])
      .then(([h, r]) => { if (!controller.signal.aborted) { setHistory(h); setReport(r); } }).catch(e => { if (!controller.signal.aborted) setError(e.message); });
    return () => controller.abort();
  }, [from, to, page, revision]);
  function exportCsv() {
    if (!report) return;
    const csv = "Date,Realized P&L INR,Executed fills\r\n" + report.days.map(d => `${d.date},${d.realizedPnl},${d.fills}`).join("\r\n");
    const url = URL.createObjectURL(new Blob([csv], { type: "text/csv;charset=utf-8" }));
    const a = document.createElement("a"); a.href = url; a.download = `stoxsim-fno-${from}-${to}.csv`; a.click(); window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  }
  return <section className={styles.card}>
    <h2>History and realized P&L</h2>
    <div className={styles.controls}><label>From <input type="date" value={from} onChange={e => { setFrom(e.target.value); setPage(0); }} /></label><label>To <input type="date" value={to} onChange={e => { setTo(e.target.value); setPage(0); }} /></label><button type="button" onClick={() => refresh(n => n + 1)}>Refresh history</button><button type="button" disabled={!report} onClick={exportCsv}>Export daily P&L CSV</button></div>
    {error && <p role="alert">{error}</p>}
    {report && <><strong>Realized P&L ₹{report.realizedPnl.toLocaleString("en-IN")}</strong><p>All fills in the selected dates · Asia/Kolkata · Simulated charges ₹0</p><div className={styles.pnlDays}>{report.days.map(d => <button type="button" key={d.date} onClick={() => { setFrom(d.date); setTo(d.date); setPage(0); }}>{d.date}<br />₹{d.realizedPnl.toLocaleString("en-IN")}<br />{d.fills} fills</button>)}</div></>}
    {history?.items.map(fill => <div className={styles.future} key={fill.id}><div><strong>{fill.symbol}</strong><p>{fill.action} · {fill.lots} lots · ₹{fill.price} · {new Date(fill.filledAt).toLocaleString("en-IN", { timeZone: "Asia/Kolkata" })}</p></div><span>Realized ₹{fill.realizedPnl.toLocaleString("en-IN")}</span></div>)}
    {history && history.total === 0 && <p>No fills in this date range.</p>}
    <div className={styles.controls}><button type="button" disabled={page === 0 || !history} onClick={() => setPage(p => p - 1)}>Previous page</button><span>Page {page + 1} · {history?.total ?? "—"} fills</span><button type="button" disabled={!history || (page + 1) * 50 >= history.total} onClick={() => setPage(p => p + 1)}>Next page</button></div>
  </section>;
}
