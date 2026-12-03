"use client";

import { useState } from "react";
import { authenticatedRequest, session } from "../../../campus/client";
import shell from "../../../learn/learn.module.css";
import styles from "../../../components/LearnerExperience.module.css";

interface RecoveryResult { status: string; providerReference: string | null }

export default function BillingSupportPage() {
  const [checkout, setCheckout] = useState("");
  const [reference, setReference] = useState("");
  const [checked, setChecked] = useState(false);
  const [busy, setBusy] = useState(false);
  const [status, setStatus] = useState("");
  const [error, setError] = useState("");
  const validId = /^[0-9a-f-]{36}$/i.test(checkout.trim());

  async function apply(close: boolean) {
    setBusy(true);
    setStatus("");
    setError("");
    const path = `billing/admin/checkouts/${checkout.trim()}/${close ? "close-uncreated" : "recover"}`;
    try {
      const result = await authenticatedRequest<RecoveryResult>(path, {
        method: "POST",
        body: JSON.stringify(close ? { providerChecked: checked } : { providerReference: reference.trim() }),
      }, session()?.user.id);
      setStatus(close ? "Uncreated checkout closed. The learner can start a new checkout."
        : `Provider subscription verified. Checkout status: ${result.status.toLowerCase()}.`);
      setChecked(false);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not update the checkout.");
    } finally {
      setBusy(false);
    }
  }

  return <main id="main-content" className={shell.shell} aria-busy={busy}>
    <header><a href="/settings">Account settings</a><h1>Billing support</h1></header>
    <section className={styles.card}>
      <label>StoxSim checkout reference
        <input value={checkout} maxLength={36} disabled={busy} onChange={e => { setCheckout(e.target.value); setChecked(false); }} />
      </label>
      <h2>Recover a Razorpay checkout</h2>
      <p>Find the checkout in Razorpay using its StoxSim reference in subscription notes.</p>
      <label>Razorpay subscription ID
        <input value={reference} maxLength={120} disabled={busy} onChange={e => { setReference(e.target.value); setChecked(false); }} />
      </label>
      <button type="button" disabled={busy || !validId || !/^sub_[A-Za-z0-9]+$/.test(reference.trim())}
        onClick={() => void apply(false)}>Verify and recover checkout</button>
    </section>
    <section className={styles.card}>
      <h2>Close an uncreated checkout</h2>
      <p>Use this after at least 24 hours and only if you have verified in Razorpay that no subscription was created. If a matching subscription exists, recover it above.</p>
      <label className={styles.check}><input type="checkbox" checked={checked} disabled={busy} onChange={e => setChecked(e.target.checked)} />
        I checked the provider and found no subscription for this reference.
      </label>
      <button type="button" className={styles.secondary} disabled={busy || !validId || !checked || Boolean(reference.trim())}
        onClick={() => void apply(true)}>Close uncreated checkout</button>
    </section>
    {status && <p role="status">{status}</p>}
    {error && <p role="alert" className={styles.error}>{error}</p>}
  </main>;
}
