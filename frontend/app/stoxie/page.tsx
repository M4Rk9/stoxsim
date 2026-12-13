"use client";
import Image from "next/image";
import {useEffect, useRef, useState, type FormEvent} from "react";
import Brand from "../components/Brand";
import NewsSourceLinks from "../components/NewsSourceLinks";
import {authenticatedRequest, session} from "../campus/client";
import {listing, newsPath, safeNewsLink, finwizHref, type Listing, type MarketRegion} from "../lib/research-insights";
import {stockHref} from "../lib/stock-links";
import styles from "../components/Growth.module.css";
import editorial from "./stoxie.module.css";

type Article = {headline:string; source:string; url:string; publishedAt:string; imageUrl?:string|null; imageAttribution?:string|null};
type News = {status:"AVAILABLE"|"EMPTY"|"DISABLED"|"UNAVAILABLE"; provider:string; checkedAt:string; articles:Article[]; message:string};
type Explanation = {answer:string; answerKind:string; disclaimer:string; finwizTier:string};
const time = (s:string) => Number.isFinite(Date.parse(s)) ? new Date(s).toLocaleString() : "Time unavailable";
function ArticleImage({article}:{article:Article}) {
  const [failed,setFailed]=useState(false);
  if(!article.imageUrl||!article.imageAttribution||failed)return null;
  // Only backend-approved provider hosts use the same-origin image optimizer.
  try { const url=new URL(article.imageUrl);if(url.protocol!=="https:"||!["assets.upstox.com","cdn.benzinga.com"].includes(url.hostname))return null; } catch {return null;}
  return <figure className={editorial.picture}><Image src={article.imageUrl} alt="" width={900} height={506} sizes="(max-width:620px) 90vw, 440px" onError={()=>setFailed(true)}/><figcaption>{article.imageAttribution}</figcaption></figure>;
}
const topics:Record<string,RegExp> = {Earnings:/\b(earnings|profit|revenue|quarter|results)\b/i, Economy:/\b(inflation|rates?|GDP|economy|economic|central bank|RBI|Fed)\b/i, Technology:/\b(technology|software|AI|semiconductor|chip)\b/i, Energy:/\b(oil|gas|energy|renewable)\b/i};

export default function Stoxie() {
  const [owner,setOwner] = useState<string|null>(null);
  const [region,setRegion] = useState<MarketRegion>("INDIA"), [exchange,setExchange] = useState("NSE"), [symbol,setSymbol] = useState("");
  const [mode,setMode] = useState("company"), [watchlist,setWatchlist] = useState<Listing[]>([]), [watchError,setWatchError] = useState("");
  const [selected,setSelected] = useState<Listing|null>(null), [loadedRegion,setLoadedRegion] = useState<MarketRegion>("INDIA");
  const [news,setNews] = useState<News|null>(null), [filter,setFilter] = useState(""), [topic,setTopic] = useState("");
  const [busy,setBusy] = useState(false), [error,setError] = useState(""), [consent,setConsent] = useState(false);
  const [explanation,setExplanation] = useState<{url:string; value:Explanation}|null>(null), [explaining,setExplaining] = useState("");
  const generation = useRef(0), last = useRef(0), aiRequest = useRef<{url:string; id:string}|null>(null);
  useEffect(() => {
    const current=session();setOwner(current?.user.id??null);let active=true;
    if(current) void authenticatedRequest<{items:Listing[]}>("watchlists/default",{},current.user.id)
      .then(w=>{if(active&&session()?.user.id===current.user.id)setWatchlist(Array.isArray(w.items)?w.items:[]);})
      .catch(()=>{if(active)setWatchError("Watchlist unavailable. You can enter a listing manually.");});
    return()=>{active=false;generation.current++;};
  },[]);
  async function load(event:FormEvent) {
    event.preventDefault();const item=mode==="company"?listing(region,exchange,symbol):null;
    if(mode==="company"&&!item){setError("Enter a supported exchange and valid symbol.");return;}
    if(!owner||session()?.user.id!==owner||busy||explaining)return;
    if(Date.now()-last.current<10000){setError("Please allow ten seconds between news requests.");return;}
    last.current=Date.now();const id=++generation.current;
    setBusy(true);setError("");setNews(null);setSelected(item);setLoadedRegion(region);setFilter("");setTopic("");setExplanation(null);aiRequest.current=null;
    try {
      const data=await authenticatedRequest<News>(item?newsPath(item):`instruments/news/${region}`,{},owner);
      if(id===generation.current&&session()?.user.id===owner)setNews(data);
    } catch(e) {if(id===generation.current)setError(e instanceof Error?e.message:"News unavailable.");}
    finally {if(id===generation.current)setBusy(false);}
  }
  async function explain(article:Article) {
    if(!owner||!consent||explaining||busy||session()?.user.id!==owner)return;
    const gen=generation.current;setExplaining(article.url);setError("");setExplanation(null);
    if(aiRequest.current?.url!==article.url)aiRequest.current={url:article.url,id:crypto.randomUUID()};
    try {
      const value=await authenticatedRequest<Explanation>("finwiz/news",{method:"POST",body:JSON.stringify({region:loadedRegion,exchange:selected?.exchange,symbol:selected?.symbol,articleUrl:article.url,requestId:aiRequest.current.id,shareHeadline:true})},owner);
      if(gen===generation.current&&session()?.user.id===owner){setExplanation({url:article.url,value});aiRequest.current=null;}
    } catch(e) {if(gen===generation.current)setError(e instanceof Error?e.message:"Explanation unavailable.");}
    finally {if(gen===generation.current)setExplaining("");}
  }
  const articles=(news?.articles??[]).filter(a=>safeNewsLink(a.url)&&(!filter||[a.headline,a.source].join(" ").toLowerCase().includes(filter.toLowerCase()))&&(!topic||topics[topic].test(a.headline)));
  return <main id="main-content" tabIndex={-1} className={styles.shell}>
    <header><Brand/><a href="/market-discovery">Market discovery</a></header>
    <div className={editorial.masthead}><span>THE RESEARCH DESK</span><h1>Stoxie</h1><p>Read the source. Understand the context. Form your own view.</p></div>
    {!owner?<section className={styles.panel}><h2>Explore company news</h2><p><a href="/#get-started">Sign in</a> to load news for a supported company. <a href="/features/stoxie">Read the free Stoxie guide</a>.</p></section>:<section className={styles.panel}>
      <h2>Company and market briefings</h2>
      {watchError&&<p>{watchError}</p>}
      {watchlist.length>0&&<div className={styles.controls}><label>Choose from your watchlist<select disabled={busy||!!explaining} value="" onChange={e=>{if(!e.target.value)return;const i=watchlist[Number(e.target.value)];if(i){setMode("company");setRegion(i.marketRegion);setExchange(i.exchange);setSymbol(i.symbol);}}}><option value="">Select a listing</option>{watchlist.map((i,n)=><option key={i.exchange+":"+i.symbol} value={n}>{i.symbol} · {i.exchange}</option>)}</select></label></div>}
      <form className={styles.controls} onSubmit={load}>
        <label>Briefing<select disabled={busy||!!explaining} value={mode} onChange={e=>setMode(e.target.value)}><option value="company">Company</option><option value="market">Market briefing</option></select></label>
        <label>Market<select value={region} disabled={busy||!!explaining} onChange={e=>{const r=e.target.value as MarketRegion;setRegion(r);setExchange(r==="INDIA"?"NSE":"NASDAQ");}}><option value="INDIA">India</option><option value="UNITED_STATES">US</option></select></label>
        {mode==="company"&&<><label>Exchange<select value={exchange} disabled={busy||!!explaining} onChange={e=>setExchange(e.target.value)}>{(region==="INDIA"?["NSE","BSE"]:["NASDAQ","NYSE","NYSE_ARCA","AMEX","CBOE"]).map(x=><option key={x}>{x}</option>)}</select></label><label>Symbol<input required maxLength={100} value={symbol} disabled={busy||!!explaining} onChange={e=>setSymbol(e.target.value)} placeholder="e.g. INFY"/></label></>}
        <button type="submit" className={styles.primary} disabled={busy||!!explaining}>{busy?"Checking headlines…":mode==="company"?"Load company news":"Load market briefing"}</button>
      </form>
      <p className={styles.muted}>News is requested when you load a briefing, with no background polling. Coverage varies by listing and provider.</p>
      {error&&<p role="alert">{error}</p>}{selected&&error&&!news&&<NewsSourceLinks item={selected}/>}
      {news&&<><h3>{selected?`${selected.symbol} · ${selected.exchange}`:loadedRegion==="INDIA"?"Selected Indian companies":"US provider briefing"}</h3><p>{news.message}</p><p className={styles.muted}>{news.provider} · {news.status} · Checked {time(news.checkedAt)}</p>
        {news.status==="AVAILABLE"&&news.articles.length>0&&<>
          <div className={styles.controls}><label>Filter headlines or sources<input type="search" maxLength={200} value={filter} onChange={e=>setFilter(e.target.value)}/></label><label>Headline topic<select value={topic} onChange={e=>setTopic(e.target.value)}><option value="">All headlines</option>{Object.keys(topics).map(t=><option key={t}>{t}</option>)}</select></label></div>
          <p className={styles.muted}>Topics match words in these headlines; they are not verified sector classifications or a complete news search.</p>
          <label className={editorial.consent}><input type="checkbox" checked={consent} onChange={e=>setConsent(e.target.checked)}/><span>Allow the selected headline and source metadata to be sent to Finwiz’s AI provider when I request an explanation.</span></label>
          <div className={editorial.articles}>{articles.map(a=><article className={editorial.article} key={a.url}>
            <ArticleImage article={a}/><p className={editorial.source}>{a.source} · <time dateTime={a.publishedAt}>{time(a.publishedAt)}</time></p><h3><a href={safeNewsLink(a.url)!} target="_blank" rel="noopener noreferrer" referrerPolicy="no-referrer">{a.headline}</a></h3>
            <button className={styles.button} disabled={!consent||!!explaining} onClick={()=>void explain(a)}>{explaining===a.url?"Explaining…":"Explain headline with Finwiz"}</button>
            {explanation?.url===a.url&&<aside aria-live="polite"><p className={editorial.explanation}>{explanation.value.answer}</p><small>{explanation.value.finwizTier} · Headline-only explanation. {explanation.value.disclaimer}</small></aside>}
          </article>)}</div>{!articles.length&&<p>No matching headlines. Try another filter.</p>}
        </>}
        {(news.status!=="AVAILABLE"||!news.articles.length)&&selected&&<NewsSourceLinks item={selected}/>}
        {selected&&<nav className={styles.links} aria-label="Continue researching"><a href={stockHref(selected.exchange,selected.symbol)}>Company research</a><a href={finwizHref(selected)}>Explore fundamentals with Finwiz</a><a href={"/journal?"+new URLSearchParams({exchange:selected.exchange,symbol:selected.symbol})}>Record a research thesis</a></nav>}
      </>}
    </section>}
    <section className={styles.panel}><h2>Interpret headlines carefully</h2><p>Check the original source, publication time, financial disclosures and what the market already expected. Headlines are not recommendations. A Finwiz explanation sees the selected headline, not the full article; interpretation can be wrong. Your existing AI tier and allowance apply.</p><a href="/academy/gamestop-short-squeeze">Learn how news and market structure interact</a></section>
  </main>;
}
