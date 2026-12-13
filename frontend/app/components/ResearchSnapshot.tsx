"use client";
import MarketVisuals, {type Breadth} from "./MarketVisuals";
import {useEffect,useRef,useState} from "react";
import {authenticatedRequest,session} from "../campus/client";
import type {MarketRegion} from "../lib/research-insights";
import {stockHref} from "../lib/stock-links";
import styles from "./Growth.module.css";
type Quote={code:string;label:string;exchange:string;value?:number|null;changePercent?:number|null;dataStatus:string;exchangeTimestamp?:string;pricingSource?:string};
type Mover={symbol:string;name:string;exchange:string;changePercent?:number|null;dataStatus:string;priceTimestamp?:string;pricingSource?:string};
type Movers={universe:string;generatedAt?:string;dataStatus:string;gainers:Mover[];losers:Mover[];breadth?:Breadth|null};
const fmt=(v?:number|null)=>typeof v==="number"&&Number.isFinite(v)?v.toLocaleString("en-IN",{maximumFractionDigits:2}):"—";
const time=(s?:string)=>s&&Number.isFinite(Date.parse(s))?new Date(s).toLocaleString():"Time unavailable";
export default function ResearchSnapshot(){
 const [owner,setOwner]=useState<string|null>(null),[region,setRegion]=useState<MarketRegion>("INDIA"),[data,setData]=useState<{region:MarketRegion;quotes:Quote[];movers:Movers|null}|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState("");
 const gen=useRef(0);const last=useRef(0);
 useEffect(()=>{setOwner(session()?.user.id??null);return()=>{gen.current++;};},[]);
 async function load(){if(!owner||session()?.user.id!==owner||busy)return;if(Date.now()-last.current<10000){setError("Please allow ten seconds between snapshot requests.");return;}last.current=Date.now();const request=++gen.current;setBusy(true);setError("");setData(null);try{
 const suffix="?marketRegion="+region;const [quotes,movers]=await Promise.allSettled([authenticatedRequest<Quote[]>("market/indices"+suffix,{},owner),authenticatedRequest<Movers>("market/movers"+suffix,{},owner)]);
 if(request!==gen.current||session()?.user.id!==owner)return;
 if(quotes.status==="rejected"&&movers.status==="rejected")throw Error("Market snapshots are unavailable. Try again later.");
 setData({region,quotes:quotes.status==="fulfilled"&&Array.isArray(quotes.value)?quotes.value:[],movers:movers.status==="fulfilled"?movers.value:null});
 if(quotes.status==="rejected"||movers.status==="rejected")setError("Some market data is unavailable.");
 }catch(e){if(request===gen.current)setError(e instanceof Error?e.message:"Market snapshots are unavailable.");}finally{if(request===gen.current)setBusy(false);}}
 return <section className={styles.panel} aria-labelledby="snapshot-heading"><h2 id="snapshot-heading">Market snapshot</h2><p>Available index levels and selected market movers, with provider status and timestamps. No automatic refresh.</p>{!owner?<p><a href="/#get-started">Sign in free</a> to request available market data. Public educational content remains accessible below.</p>:<><div className={styles.controls}><label>Market<select disabled={busy} value={region} onChange={e=>{setRegion(e.target.value as MarketRegion);setData(null);setError("");last.current=0;}}><option value="INDIA">India · INR</option><option value="UNITED_STATES">United States · USD</option></select></label><button className={styles.primary} type="button" disabled={busy} onClick={load}>{busy?"Loading snapshot…":"Load market snapshot"}</button></div><p className={styles.muted}>Requests are limited to one snapshot every ten seconds per page. Coverage may be delayed, stale or unavailable.</p>{error&&<p role="status">{error}</p>}{data?.region===region&&<><div className={styles.grid}>{data.quotes.map(q=><article key={q.code} className={styles.card}><div className={styles.quote}><span>{q.label} · {q.exchange}</span><strong>{fmt(q.value)}</strong><span>{fmt(q.changePercent)}{q.changePercent!=null?"%":""}</span><small>{q.dataStatus} · {q.pricingSource??"Source unavailable"} · {time(q.exchangeTimestamp)}</small></div></article>)}</div>{data.quotes.length===0&&<p>No index values available.</p>}{data.movers&&<><MarketVisuals movers={[...data.movers.gainers,...data.movers.losers]} indices={data.quotes} breadth={data.movers.breadth} universe={data.movers.universe} status={data.movers.dataStatus}/><h3>Selected movers</h3><p>{data.movers.universe} · {data.movers.dataStatus} · {time(data.movers.generatedAt)}</p><div className={styles.grid}>{(["gainers","losers"] as const).map(group=><div className={styles.card} key={group}><h3>{group==="gainers"?"Gainers":"Losers"}</h3>{data.movers![group]?.slice(0,5).map(m=><div key={m.exchange+":"+m.symbol} className={styles.quote}><a href={stockHref(m.exchange,m.symbol)}>{m.symbol} · {m.exchange}</a><span>{fmt(m.changePercent)}{m.changePercent!=null?"%":""}</span><small>{m.dataStatus} · {m.pricingSource??"Source unavailable"} · {time(m.priceTimestamp)}</small></div>)}{!data.movers![group]?.length&&<p>No results available.</p>}</div>)}</div></>}</>}</>}</section>;
}
