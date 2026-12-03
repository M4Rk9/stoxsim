"use client";
import { useEffect, useState } from "react";
import { authenticatedRequest } from "../../campus/client";
import PriceHistoryChart from "../../components/PriceHistoryChart";
import type { PriceCandle } from "../../lib/candle-patterns";
import styles from "./derivatives.module.css";

type Analytics = { spot: number | null; retrievedAt: string; contracts: Record<string, Record<string, number | null>> };
export default function MarketData({ underlying, expiry, contractId, providerKey }: { underlying: string; expiry: string; contractId?: string; providerKey?: string }) {
  const [analytics, setAnalytics] = useState<Analytics>();
  const [interval, setInterval] = useState("5m");
  const [indexChart, setIndexChart] = useState(false);
  const [candles, setCandles] = useState<PriceCandle[]>([]);
  const [error, setError] = useState("");
  const [analyticsError, setAnalyticsError] = useState("");
  const [loading, setLoading] = useState(false);
  const [revision, refresh] = useState(0);
  useEffect(() => {
    const timer = window.setInterval(() => { if (!document.hidden) refresh(n => n + 1); }, 15000);
    return () => window.clearInterval(timer);
  }, []);
  useEffect(() => {
    const controller = new AbortController();
    setAnalytics(undefined); setAnalyticsError("");
    if (expiry) authenticatedRequest<Analytics>(`derivatives/analytics?${new URLSearchParams({ underlying, expiry })}`, { signal: controller.signal })
      .then(r => { if (!controller.signal.aborted) setAnalytics(r); }).catch(e => { if (!controller.signal.aborted) setAnalyticsError(e.message); });
    return () => controller.abort();
  }, [underlying, expiry, revision]);
  useEffect(() => {
    const controller = new AbortController();
    setCandles([]); setError("");
    if (!contractId) return;
    setLoading(true);
    authenticatedRequest<{ candles: PriceCandle[] }>(`derivatives/candles?${new URLSearchParams({ contractId, underlying: String(indexChart), interval })}`, { signal: controller.signal })
      .then(r => { if (!controller.signal.aborted) setCandles(r.candles); })
      .catch(e => { if (!controller.signal.aborted) setError(e.message); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [contractId, interval, indexChart, revision]);
  const metrics = providerKey ? analytics?.contracts[providerKey] : undefined;
  return <section className={styles.card} aria-label="F&O market data">
    <h2>{underlying.replace("NSE_INDEX|", "")}</h2>
    <p>Index spot {analytics?.spot?.toLocaleString("en-IN") ?? "—"}</p>
    {analytics && <small>Upstox snapshot retrieved {new Date(analytics.retrievedAt).toLocaleTimeString("en-IN")} · Refreshes every 15 seconds while visible</small>}
    {analyticsError && <p role="status">Index and option analytics unavailable. {analyticsError}</p>}
    {contractId && <>
      <div className={styles.controls}>
        <button type="button" aria-pressed={!indexChart} onClick={() => setIndexChart(false)}>Contract chart</button>
        <button type="button" aria-pressed={indexChart} onClick={() => setIndexChart(true)}>Index chart</button>
        <label>Chart interval <select value={interval} onChange={e => setInterval(e.target.value)}>{["1m", "5m", "15m", "1h", "1d"].map(value => <option key={value}>{value}</option>)}</select></label>
        <button type="button" onClick={() => refresh(n => n + 1)}>Refresh chart</button>
      </div>
      <PriceHistoryChart candles={candles} loading={loading} error={error} currency="INR" exchange="NSE" provider="Upstox" interval={interval} />
      {metrics && <dl className={styles.totals}>{[["openInterest", "Open interest"], ["delta", "Delta"], ["gamma", "Gamma"], ["theta", "Theta"], ["vega", "Vega"], ["iv", "IV"]].map(([key, name]) => <div key={key}><dt>{name}</dt><dd>{metrics[key] ?? "—"}</dd></div>)}</dl>}
    </>}
  </section>;
}
