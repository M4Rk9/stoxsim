"use client";
import {useEffect, useRef, useState} from "react";
import {authenticatedRequest,session} from "../campus/client";
import type {Definition,Result} from "./ScenarioLab";
import styles from "../components/Growth.module.css";
type Input={scenarioId:string; version:number; title?:string; customShocks?:number[]};
type Comparison={requestId:string;accountId:string;valuedAt:string;currency:string;creditsUsed:number;results:Result[]};
const fmt=(v:number|null|undefined)=>v==null?"—":v.toLocaleString("en-IN",{maximumFractionDigits:2});
const colors=["#16865c","#477bc7","#b36c19","#9b57b1"];
export default function ScenarioComparison({accountId,catalog,remaining,busy,onBusy,onSpent,custom}:{accountId:string;catalog:Definition[];remaining:number;busy:boolean;onBusy:(v:boolean)=>void;onSpent:(n:number)=>void;custom?:Input}) {
  const [chosen,setChosen]=useState<string[]>(["selloff","recovery"]),[data,setData]=useState<Comparison|null>(null),[error,setError]=useState("");
  const [hidden,setHidden]=useState<string[]>([]),[step,setStep]=useState(0);
  const pending=useRef<{signature:string;id:string}|null>(null),alive=useRef(true),flight=useRef(false);
  useEffect(()=>{alive.current=true;return()=>{alive.current=false;};},[]);
  const options=catalog.filter(d=>d.id!=="custom"||custom);
  const inputs=chosen.map(id=>id==="custom"?custom:catalog.find(d=>d.id===id)).filter(Boolean);
  const valid=chosen.length>=2&&chosen.length<=4&&inputs.length===chosen.length;
  async function compare(){
    if(!valid||busy||flight.current||remaining<chosen.length)return;
    const owner=session()?.user.id;if(!owner)return;
    const scenarios=chosen.map(id=>id==="custom"?custom!:{scenarioId:id,version:catalog.find(d=>d.id===id)!.version});
    const signature=JSON.stringify({accountId,scenarios});
    if(pending.current?.signature!==signature)pending.current={signature,id:crypto.randomUUID()};
    flight.current=true;onBusy(true);setError("");
    try {
      const value=await authenticatedRequest<Comparison>(`accounts/${accountId}/scenarios/compare`,{method:"POST",body:JSON.stringify({requestId:pending.current.id,scenarios})},owner);
      if(alive.current&&session()?.user.id===owner){setData(value);setHidden([]);setStep(0);pending.current=null;onSpent(value.creditsUsed);}
    } catch(e){if(alive.current)setError(e instanceof Error?e.message:"Comparison unavailable.");}
    finally{flight.current=false;if(alive.current)onBusy(false);}
  }
  const maxStep=Math.max(0,...(data?.results.map(r=>r.projection.steps.length-1)??[]));
  const values=data?.results.flatMap(r=>r.projection.steps.map(s=>s.equity))??[];
  const min=Math.min(...values),max=Math.max(...values);
  const x=(n:number)=>50+n/Math.max(1,maxStep)*610;
  const y=(v:number)=>195-(v-min)/Math.max(1,max-min)*155;
  return <section className={styles.panel} aria-label="Same-baseline scenario comparison">
    <h2>Compare from one portfolio snapshot</h2><p>Choose two to four paths. All start with identical holdings, cash and prices. Each path uses one credit; reviewing the comparison uses none.</p>
    <fieldset disabled={busy} className={styles.controls}><legend>Paths to compare</legend>{options.map(d=><label key={d.id}><span><input type="checkbox" checked={chosen.includes(d.id)} onChange={e=>{setChosen(p=>e.target.checked?[...p,d.id]:p.filter(i=>i!==d.id));pending.current=null;}}/> {d.id==="custom"?custom?.title:d.title}</span></label>)}</fieldset>
    <button className={styles.button} disabled={busy||!valid||remaining<chosen.length} onClick={()=>void compare()}>Compare scenarios · {chosen.length} credits</button>
    {remaining<chosen.length&&<p>Choose fewer paths or check your remaining credits.</p>}{error&&<p role="alert">{error}</p>}
    {data&&<><p>Shared snapshot: {new Date(data.valuedAt).toLocaleString()} · {data.currency}. Hypothetical paths, not historical backtests or probability distributions. Step numbers have no calendar duration.</p>
      <div className={styles.controls} aria-label="Visible comparison paths">{data.results.map((r,i)=><button key={i} className={styles.button} aria-pressed={!hidden.includes(String(i))} onClick={()=>setHidden(p=>p.includes(String(i))?p.filter(v=>v!==String(i)):[...p,String(i)])}>{i+1}. {r.scenario.title}</button>)}</div>
      <svg viewBox="0 0 700 235" className={styles.chart} role="img" aria-label="Scenario comparison using one portfolio baseline">
        <text x="50" y="20" fill="currentColor" fontSize="12">Portfolio value ({data.currency}) · {fmt(min)} to {fmt(max)}</text>
        <line x1="50" x2="660" y1="205" y2="205" stroke="currentColor" opacity=".25"/>
        <line x1={x(step)} x2={x(step)} y1="35" y2="205" stroke="currentColor" strokeDasharray="3 4"/>
        {data.results.map((r,i)=>hidden.includes(String(i))?null:<g key={i}><polyline points={r.projection.steps.map(s=>`${x(s.step)},${y(s.equity)}`).join(" ")} fill="none" stroke={colors[i]} strokeWidth="3" strokeDasharray={i===0?undefined:`${10-i*2} 3`}/>{r.projection.steps.map(s=><circle key={s.step} cx={x(s.step)} cy={y(s.equity)} r="4" fill={colors[i]}><title>{r.scenario.title}, step {s.step}: {fmt(s.equity)} {data.currency}</title></circle>)}</g>)}
        <text x="50" y="228" fill="currentColor" fontSize="12">Step 0</text><text x="620" y="228" fill="currentColor" fontSize="12">Step {maxStep}</text>
      </svg>
      <label>Inspect step {step}<input aria-label="Comparison step" type="range" min={0} max={maxStep} value={step} onChange={e=>setStep(Number(e.target.value))}/></label>
      <div style={{overflowX:"auto"}}><table className={styles.table}><caption>Results in {data.currency}; a dash means the path has no such step.</caption><thead><tr><th>Scenario</th><th>Value at step {step}</th><th>Final return</th><th>Maximum drawdown</th></tr></thead><tbody>{data.results.map((r,i)=><tr key={i}><th>{i+1}. {r.scenario.title}</th><td>{fmt(r.projection.steps.find(s=>s.step===step)?.equity)}</td><td>{fmt(r.projection.returnPercent)}%</td><td>{fmt(r.projection.maximumDrawdownPercent)}%</td></tr>)}</tbody></table></div>
      <details><summary>Compare holding-level impacts</summary>{data.results.map((r,i)=><div key={i}><h3>{r.scenario.title}</h3><div style={{overflowX:"auto"}}><table className={styles.table}><thead><tr><th>Holding</th><th>Starting value</th><th>Ending value</th><th>Change</th></tr></thead><tbody>{r.positions.map(p=><tr key={p.exchange+p.symbol}><th>{p.exchange}:{p.symbol}</th><td>{fmt(p.startingValue)}</td><td>{fmt(p.endingValue)}</td><td>{fmt(p.change)}</td></tr>)}</tbody></table></div></div>)}</details>
      <details><summary>Comparison assumptions</summary><ul>{data.results[0]?.assumptions.map(a=><li key={a}>{a}</li>)}</ul></details>
      <p><a href="/journal">Review your thesis in the strategy journal</a></p>
    </>}
  </section>;
}
