"use client";
import { useEffect, useRef, useState } from "react";
import { authenticatedRequest } from "../../campus/client";
import styles from "./derivatives.module.css";
type Pending = { id: string; contractId: string; symbol: string; action: string; lots: number; kind: string; threshold: number; status: string; version: number };
export function PendingTicket({ contractId, action, lots, disabled, onBusy }: { contractId: string; action: string; lots: number; disabled: boolean; onBusy: (v: boolean) => void }) {
  const [kind, setKind] = useState("LIMIT");
  const [threshold, setThreshold] = useState("");
  const [accepted, accept] = useState(false);
  const [message, setMessage] = useState("");
  const request = useRef<{ signature: string; key: string } | undefined>(undefined);
  const busy = useRef(false);
  const signature = JSON.stringify({ contractId, action, lots, kind, threshold });
  useEffect(() => { accept(false); setMessage(""); }, [signature]);
  async function place() {
    if (busy.current || !accepted || disabled) return;
    if (request.current?.signature !== signature) request.current = { signature, key: crypto.randomUUID() };
    busy.current = true; onBusy(true);
    try {
      await authenticatedRequest("derivatives/pending", { method: "POST", body: JSON.stringify({ contractId, action, lots, kind, threshold: Number(threshold), requestKey: request.current.key }) });
      setMessage("Pending order accepted. View it in Orders."); accept(false); request.current = undefined;
    } catch (e) { setMessage(e instanceof Error ? e.message : "Order unconfirmed. Retry unchanged to avoid a duplicate."); }
    finally { busy.current = false; onBusy(false); }
  }
  return <section className={styles.preview} aria-label="Pending order ticket">
    <h3>Scheduled execution</h3>
    <div className={styles.controls}>
      <label>Order type <select disabled={disabled} value={kind} onChange={e => setKind(e.target.value)}><option value="LIMIT">Limit</option><option value="STOP">Stop-loss / stop entry</option>{action === "CLOSE" && <option value="TARGET">Target</option>}</select></label>
      <label>Trigger / limit price <input disabled={disabled} type="number" min="0.000001" step="any" value={threshold} onChange={e => setThreshold(e.target.value)} /></label>
    </div>
    <p>{lots} lots · {action.replaceAll("_", " ")} · {kind} at ₹{threshold || "—"}. Valid until contract expiry or cancellation. Funds are checked at execution and remain available for other trades. Stop orders execute at the available market price after triggering and may fill beyond the trigger. Monitoring uses periodic fresh quotes during regular market sessions.</p>
    {action === "CLOSE" && <p>A position change cancels its outstanding closing orders, including the companion stop or target.</p>}
    <label><input type="checkbox" checked={accepted} disabled={disabled} onChange={e => accept(e.target.checked)} /> I reviewed the order and execution conditions.</label>
    <button type="button" disabled={disabled || !accepted || !Number.isFinite(Number(threshold)) || Number(threshold) <= 0 || !Number.isInteger(lots) || lots < 1 || lots > 100} onClick={place}>Place pending order</button>
    {message && <p role="status">{message}</p>}
  </section>;
}
export default function OrderManagement() {
  const [orders, setOrders] = useState<Pending[]>([]);
  const [revision, refresh] = useState(0);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [edit, setEdit] = useState<Pending>();
  const [lots, setLots] = useState("");
  const [price, setPrice] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    authenticatedRequest<Pending[]>("derivatives/pending", { signal: controller.signal }).then(setOrders).catch(e => { if (!controller.signal.aborted) setError(e.message); });
    return () => controller.abort();
  }, [revision]);
  async function change(order: Pending, cancel: boolean) {
    if (busy) return;
    setBusy(true); setError("");
    try {
      await authenticatedRequest(`derivatives/pending/${order.id}${cancel ? `?version=${order.version}` : ""}`, { method: cancel ? "DELETE" : "PATCH", ...(cancel ? {} : { body: JSON.stringify({ version: order.version, lots: Number(lots), threshold: Number(price) }) }) });
      setEdit(undefined); refresh(n => n + 1);
    } catch (e) { setError(e instanceof Error ? e.message : "Order update failed"); refresh(n => n + 1); }
    finally { setBusy(false); }
  }
  return <section className={styles.card}>
    <h2>Pending orders and recent updates</h2><button type="button" onClick={() => refresh(n => n + 1)}>Refresh orders</button>
    {error && <p role="alert">{error}</p>}
    {!orders.length && <p>No pending orders.</p>}
    {orders.map(order => <div className={styles.future} key={order.id}><div><strong>{order.symbol}</strong><p>{order.action} · {order.kind} · {order.lots} lots · ₹{order.threshold} · {order.status}</p></div>{order.status === "PENDING" && <>
      <button type="button" disabled={busy} onClick={() => { setEdit(order); setLots(String(order.lots)); setPrice(String(order.threshold)); }}>Modify</button>
      <button type="button" disabled={busy} onClick={() => change(order, true)}>Cancel order</button>
    </>}</div>)}
    {edit && <div className={styles.controls}><label>New lots <input type="number" min="1" max="100" value={lots} onChange={e => setLots(e.target.value)} /></label><label>New price <input type="number" step="any" min="0" value={price} onChange={e => setPrice(e.target.value)} /></label><button type="button" disabled={busy} onClick={() => change(edit, false)}>Save order changes</button><button type="button" onClick={() => setEdit(undefined)}>Discard edit</button></div>}
  </section>;
}
