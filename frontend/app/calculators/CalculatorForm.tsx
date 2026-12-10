"use client";
import {useEffect,useState} from "react";
import {calculators,calculate} from "./models";
import {initialInputs,readConfiguration,configurationQuery,breakdown,growthSeries,type Result} from "./visuals";
import {Bars} from "../components/EducationVisual";
import styles from "../components/Education.module.css";
const money=(n:number)=>n.toLocaleString("en-IN",{style:"currency",currency:"INR",maximumFractionDigits:2});
function Visual({slug,result}:{slug:string;result:Result}){
 const parts=breakdown(slug,result);const growth=growthSeries(slug,result);
 const donut=slug==="sip"||slug==="compound-interest";
 const fraction=donut&&result.value>0?Math.min(1,Math.max(0,parts[0].value/result.value)):0;
 const max=Math.max(1,...growth.map(p=>p.value));
 const points=growth.map(p=>[12+276*p.year/Math.max(1,growth.at(-1)?.year??1),104-90*p.value/max].join(",")).join(" ");
 return <>{donut&&<><svg className={styles.donut} viewBox="0 0 160 160" aria-hidden="true"><circle cx="80" cy="80" r="59" stroke="#15966b" strokeWidth="20" fill="none"/><circle cx="80" cy="80" r="59" stroke="#7890a7" strokeWidth="20" fill="none" strokeDasharray={fraction*370.708+" 370.708"} transform="rotate(-90 80 80)"/></svg><div className={styles.legend}>{parts.map(p=><span key={p.label}>{p.label}: {money(p.value)}</span>)}</div></>}
 {growth.length>0&&<figure className={styles.visual}><figcaption>Projected balance over time</figcaption><svg viewBox="0 0 300 118" className={styles.growth} aria-hidden="true"><path d="M12 14V104H288" stroke="currentColor" opacity=".3" fill="none"/><polyline points={points} fill="none" stroke="#15966b" strokeWidth="3"/></svg><details><summary>Growth values</summary><table className={styles.chartTable}><thead><tr><th>Year</th><th>Balance</th></tr></thead><tbody>{growth.map(p=><tr key={p.year}><td>{p.year}</td><td>{money(p.value)}</td></tr>)}</tbody></table></details></figure>}
 {!donut&&<Bars title={slug==="trading-pnl"?"Profit and costs":"Value comparison"} unit="₹" items={parts} note={slug==="risk-to-reward"?"Distances are per share, before costs.":slug==="position-sizing"?"Planned loss excludes gaps and charges.":undefined}/>}
 {slug==="risk-to-reward"&&<p className={styles.muted}>Stop {money(result.values.stop)} · Entry {money(result.values.entry)} · Target {money(result.values.target)}</p>}</>;
}
export default function CalculatorForm({slug}:{slug:string}){
 const model=calculators.find(c=>c.slug===slug)!;
 const [inputs,setInputs]=useState(()=>initialInputs(slug));
 const [result,setResult]=useState<Result|null>(()=>calculate(model,initialInputs(slug)));
 const [message,setMessage]=useState(()=>calculate(model,initialInputs(slug)).message);
 const [shareStatus,setShareStatus]=useState("");
 useEffect(()=>{const next=readConfiguration(slug,window.location.hash.startsWith("#calc=")?window.location.hash.slice(6):"");setInputs(next);try{const r=calculate(model,next);setResult(r);setMessage(r.message);}catch(e){setResult(null);setMessage(e instanceof Error?e.message:"Check the values and try again.");}},[slug,model]);
 const update=(key:string,value:string)=>{setInputs(old=>({...old,[key]:value}));setResult(null);setMessage("");setShareStatus("");};
 return <form className={styles.calculatorGrid} onSubmit={e=>{e.preventDefault();try{const r=calculate(model,inputs);setResult(r);setMessage(r.message);}catch(err){setResult(null);setMessage(err instanceof Error?err.message:"Check the values and try again.");}}}>
 <div className={styles.inputs}>{model.fields.map(f=><label key={f.key}>{f.label}<input required type="number" min={f.min} max={f.max} step={f.whole?1:"any"} value={inputs[f.key]} onChange={e=>update(f.key,e.target.value)}/></label>)}<button type="submit">Calculate</button><button type="button" onClick={()=>{const next=initialInputs(slug);const r=calculate(model,next);setInputs(next);setResult(r);setMessage(r.message);setShareStatus("");}}>Reset inputs</button><noscript>Enable JavaScript to change inputs and calculate a result.</noscript></div>
 <div className={styles.result}><h2>Calculated result</h2><output aria-live="polite" className={!result&&message?styles.error:undefined}>{message||"Calculate to update the result."}</output>{result&&<><Visual slug={slug} result={result}/><div className={styles.share}><button type="button" onClick={async()=>{const url=new URL(window.location.pathname,window.location.origin);url.hash="calc="+configurationQuery(slug,inputs);try{await navigator.clipboard.writeText(url.href);setShareStatus("Link copied. It contains your calculator inputs.");}catch{setShareStatus(url.href);}}}>Copy calculation link</button></div><p className={styles.muted}>Shared links contain your entered amounts. Share only if you are comfortable disclosing them.</p><p aria-live="polite" className={styles.muted}>{shareStatus}</p></>}</div></form>
}
