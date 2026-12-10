import {expiryPayoff} from "../lib/research-insights";
import styles from "./Growth.module.css";
type Props={kind:"CE"|"PE"|"FUT";action:"OPEN_LONG"|"OPEN_SHORT"|"CLOSE";strike:number|null;price:number;quantity:number};
export default function ExpiryPayoff({kind,action,strike,price,quantity}:Props){
 if(action==="CLOSE")return null;
 const base=kind==="FUT"?price:strike;if(base==null||base<=0||!Number.isFinite(base))return null;
 const upper=Math.max(base*1.4,base+price*2);const lower=Math.max(0,base*.6-price);
 if(!Number.isFinite(upper)||upper<=lower)return null;
 const levels=[lower,base,upper,...(kind==="CE"?[base+price]:kind==="PE"?[Math.max(0,base-price)]:[])].filter(x=>Number.isFinite(x)&&x>=lower&&x<=upper);
 const points=[...new Set(levels)].sort((a,b)=>a-b).map(level=>({level,pnl:expiryPayoff(kind,action,strike,price,quantity,level)}));if(points.some(p=>p.pnl===null||!Number.isFinite(p.pnl)))return null;
 const max=Math.max(1,...points.map(p=>Math.abs(p.pnl!)));const coord=(p:typeof points[number])=>[24+(p.level-lower)/(upper-lower)*272,90-70*p.pnl!/max].join(",");
 const money=(n:number)=>n.toLocaleString("en-IN",{style:"currency",currency:"INR",maximumFractionDigits:2});
 return <figure className={styles.panel}><figcaption><strong>Illustrative expiry payoff for these lots</strong></figcaption><svg viewBox="0 0 320 180" className={styles.chart} role="img" aria-label="Hypothetical expiry profit and loss by underlying index level"><path d="M24 90H296" stroke="currentColor" strokeDasharray="4 4" opacity=".6"/><polyline points={points.map(coord).join(" ")} fill="none" stroke="currentColor" strokeWidth="3"/></svg><table className={styles.table}><thead><tr><th>Index level at expiry</th><th>Estimated P&amp;L</th></tr></thead><tbody>{points.map(p=><tr key={p.level}><td>{p.level.toLocaleString("en-IN",{maximumFractionDigits:2})}</td><td>{money(p.pnl!)}</td></tr>)}</tbody></table><p className={styles.muted}>Selected hypothetical index levels, using the reviewed quote and quantity; excludes charges and does not limit possible losses to this chart range.</p></figure>
}
