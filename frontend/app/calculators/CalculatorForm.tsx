"use client";
import { useState } from "react";
import { calculators, evaluate } from "./models";
import styles from "../components/LegalDocument.module.css";

export default function CalculatorForm({slug}: {slug: string}) {
  const model = calculators.find(c => c.slug === slug)!;
  const [inputs, setInputs] = useState<Record<string,string>>(() =>
    Object.fromEntries(model.fields.map(f => [f.key, String(f.initial)])));
  const [message, setMessage] = useState("");
  return <form className={styles.calculator} onSubmit={event => {
    event.preventDefault();
    try { setMessage(evaluate(model, inputs)); }
    catch (err) { setMessage(err instanceof Error ? err.message : "Check the values and try again."); }
  }}>
    {model.fields.map(f => <label key={f.key}>{f.label}
      <input required type="number" min={f.min} max={f.max} step={f.whole ? 1 : "any"} value={inputs[f.key]}
        onChange={event => {setInputs({...inputs, [f.key]: event.target.value}); setMessage("");}}/>
    </label>)}
    <button type="submit">Calculate</button><output aria-live="polite">{message}</output>
    <noscript>Enable JavaScript to change inputs and calculate a result.</noscript>
  </form>;
}
