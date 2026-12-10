import styles from "./Education.module.css";
export type Bar={label:string;value:number};
export function Bars({title,unit,items,note}:{title:string;unit:string;items:Bar[];note?:string}){
 const max=Math.max(1,...items.map(i=>Math.abs(i.value)));
 return <figure className={styles.visual}><figcaption>{title}</figcaption>{items.map(i=><div key={i.label} className={styles.barRow}><span>{i.label}: {i.value.toLocaleString("en-IN",{maximumFractionDigits:2})} {unit}</span><div className={styles.track} aria-hidden="true"><div className={i.value<0?styles.negative:styles.positive} style={{width:(Math.abs(i.value)/max*100)+"%"}}/></div></div>)}{note&&<p className={styles.muted}>{note}</p>}</figure>;
}
export function Timeline({title,items,note}:{title:string;items:{label:string;text:string}[];note:string}){return <figure className={styles.visual}><figcaption>{title}</figcaption><ol className={styles.timeline}>{items.map(i=><li key={i.label}><strong>{i.label}</strong>{i.text}</li>)}</ol><p className={styles.muted}>{note}</p></figure>}
