"use client";
import {useEffect,useRef,useState} from "react";
import {authenticatedRequest,session} from "../campus/client";
import PortfolioHistory from "../portfolio/PortfolioHistory";
import styles from "../components/Growth.module.css";
type Account={id:string;currency:string;marketRegion:string;accountLabel?:string;active:boolean;accountKind:string;sandboxSlot:number};
type Stats={closedTrades:number;wins:number;losses:number;breakeven:number;winRatePercent:number|null;averageGain:number|null;averageLoss:number|null;expectancy:number|null};
type Period={start:string;realizedNetProfit:number;exits:number};
type Report={status:string;currency:string;timezone:string;from:string;to:string;realizedNetProfit:number;statistics:Stats;openPositions:number;totalExits:number;page:number;size:number;methodology:string;weeks:Period[];months:Period[];strategies:{reflectionId:string;statistics:Stats}[];exits:{tradeId:string;exchange:string;symbol:string;at:string;quantity:number;entryCharges:number;exitCharges:number;netProfit:number;positionClosed:boolean}[]};
const fmt=(v:number|null)=>v==null?"—":v.toLocaleString("en-IN",{minimumFractionDigits:2,maximumFractionDigits:2});
const date=(offset=0)=>new Date(Date.now()+offset*86400000).toISOString().slice(0,10);
export default function TradePerformance(){
 const [accounts,setAccounts]=useState<Account[]>([]),[account,setAccount]=useState("");
 const [from,setFrom]=useState(date(-29)),[to,setTo]=useState(date()),[symbol,setSymbol]=useState("");
 const [report,setReport]=useState<Report|null>(null),[error,setError]=useState(""),[busy,setBusy]=useState(false),[history,setHistory]=useState(false);
 const owner=useRef<string|undefined>(undefined),generation=useRef(0);
 useEffect(()=>{const current=session();owner.current=current?.user.id;let active=true;
 if(current)void authenticatedRequest<Account[]>("accounts",{},current.user.id).then(items=>{if(active&&session()?.user.id===current.user.id){const available=items.filter(a=>a.active);setAccounts(available);setAccount(available[0]?.id??"");}}).catch(e=>{if(active)setError(e.message);});
 return()=>{active=false;generation.current++;};},[]);
 function changed(){generation.current++;setReport(null);setHistory(false);setError("");}
 async function load(page=0){if(!account||!owner.current||busy)return;const gen=++generation.current;setBusy(true);setError("");
 const query=new URLSearchParams({from,to,symbol:symbol.trim(),page:String(page),size:"25"});
 try{const value=await authenticatedRequest<Report>(`accounts/${account}/journal/performance?${query}`,{},owner.current);if(gen===generation.current&&session()?.user.id===owner.current)setReport(value);}
 catch(e){if(gen===generation.current){setError(e instanceof Error?e.message:"Performance unavailable.");setReport(null);}}
 finally{if(gen===generation.current)setBusy(false);}}
 const selected=accounts.find(a=>a.id===account);
 function periods(title:string,rows:Period[]){return <details><summary>{title}</summary><table className={styles.table}><thead><tr><th>Period starting</th><th>Exits</th><th>Net realized P&amp;L</th></tr></thead><tbody>{rows.map(r=><tr key={r.start}><td>{r.start}</td><td>{r.exits}</td><td>{fmt(r.realizedNetProfit)}</td></tr>)}</tbody></table>{!rows.length&&<p>No exits in this period.</p>}</details>;}
 return <section className={styles.panel} aria-label="Trade performance"><h2>Review your trade performance</h2><p>Review realized results and complete position cycles separately from your written thesis. All values stay in the selected account’s currency.</p>
 {!selected?<p>{error||"Sign in to review an active practice portfolio."}</p>:<><form className={styles.controls} onSubmit={e=>{e.preventDefault();void load();}}>
 <label>Performance portfolio<select disabled={busy} value={account} onChange={e=>{setAccount(e.target.value);changed();}}>{accounts.map(a=><option key={a.id} value={a.id}>{a.accountLabel||`${a.marketRegion} · ${a.accountKind} ${a.sandboxSlot||""}`}</option>)}</select></label>
 <label>From<input type="date" required disabled={busy} value={from} onChange={e=>{setFrom(e.target.value);changed();}}/></label><label>Through<input type="date" required disabled={busy} value={to} onChange={e=>{setTo(e.target.value);changed();}}/></label>
 <label>Symbol filter<input maxLength={100} disabled={busy} value={symbol} onChange={e=>{setSymbol(e.target.value);changed();}} placeholder="All symbols"/></label><button disabled={busy} className={styles.primary}>{busy?"Reviewing…":"Load performance"}</button></form>
 {error&&<p role="alert">{error}</p>}{report&&<><p>{report.from} through {report.to} · {report.timezone} · {report.currency}</p>
 <div className={styles.grid}>{[["Net realized P&L",fmt(report.realizedNetProfit)],["Complete position cycles",String(report.statistics.closedTrades)],["Win rate",report.statistics.winRatePercent==null?"—":`${fmt(report.statistics.winRatePercent)}%`],["Expectancy per closed cycle",fmt(report.statistics.expectancy)],["Average gain",fmt(report.statistics.averageGain)],["Average loss",fmt(report.statistics.averageLoss)]].map(([label,value])=><div key={label} className={styles.card}><span>{label}</span><p><strong>{value}</strong></p></div>)}</div>
 <p>{report.statistics.wins} winning, {report.statistics.losses} losing, {report.statistics.breakeven} breakeven completed cycles. {report.openPositions} open positions account-wide at range end.</p>
 <details><summary>How performance is calculated</summary><p>{report.methodology}</p></details>
 {periods("Weekly review",report.weeks)}{periods("Monthly review",report.months)}
 <details><summary>Strategy attribution</summary><p>Only uniquely linked acquisition notes receive attribution. A note’s financial result does not assess its reasoning quality.</p>{report.strategies.map(s=><p key={s.reflectionId}>{s.reflectionId==="UNATTRIBUTED"?"Unattributed / mixed acquisitions":`Journal note ${s.reflectionId}`}: {s.statistics.closedTrades} complete cycles; expectancy {fmt(s.statistics.expectancy)} {report.currency}</p>)}</details>
 <h3>Realized exits</h3><div style={{overflowX:"auto"}}><table className={styles.table}><thead><tr><th>Executed</th><th>Listing</th><th>Quantity</th><th>Entry / exit costs</th><th>Net P&amp;L</th><th>Position</th></tr></thead><tbody>{report.exits.map(e=><tr key={e.tradeId}><td>{new Date(e.at).toLocaleString(undefined,{timeZone:report.timezone})}</td><td>{e.exchange}:{e.symbol}</td><td>{e.quantity}</td><td>{fmt(e.entryCharges)} / {fmt(e.exitCharges)}</td><td>{fmt(e.netProfit)}</td><td>{e.positionClosed?"Closed":"Partial exit"}</td></tr>)}</tbody></table></div>
 {!report.exits.length&&<p>No matched exits in the selected period.</p>}<nav className={styles.controls} aria-label="Trade performance pages"><button type="button" disabled={busy||report.page===0} onClick={()=>void load(report.page-1)}>Previous exits</button><span>Page {report.page+1} · {report.totalExits} exits</span><button type="button" disabled={busy||(report.page+1)*report.size>=report.totalExits} onClick={()=>void load(report.page+1)}>Next exits</button></nav>
 </>}
 <button className={styles.button} type="button" onClick={()=>setHistory(v=>!v)}>{history?"Hide":"Show"} observed equity history</button>{history&&<PortfolioHistory key={account} accountId={account} currency={selected.currency??(selected.marketRegion==="INDIA"?"INR":"USD")}/>}
 </>}
 </section>;
}
