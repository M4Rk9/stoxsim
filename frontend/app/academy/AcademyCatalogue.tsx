"use client";
import {useState} from "react";
import {articles,categories,readingTime,articleKind} from "./catalog";
import PublicFeatureVisual from "../components/PublicFeatureVisual";
import styles from "../components/Education.module.css";
export default function AcademyCatalogue(){
 const [query,setQuery]=useState("");const [category,setCategory]=useState("");
 const visible=articles.filter(a=>(!category||a.topic===category)&&[a.title,a.topic,a.summary].join(" ").toLowerCase().includes(query.trim().toLowerCase()));
 return <><div className={styles.filters}><label>Search Academy<input type="search" value={query} onChange={e=>setQuery(e.target.value)} placeholder="Search crashes, risk, markets…"/></label><label>Category<select value={category} onChange={e=>setCategory(e.target.value)}><option value="">All topics</option>{categories.filter(c=>articles.some(a=>a.topic===c)).map(c=><option key={c}>{c}</option>)}</select></label></div><p aria-live="polite">{visible.length} lessons</p>{categories.map(topic=>{const group=visible.filter(a=>a.topic===topic);return group.length?<section key={topic}><h2>{topic}</h2><div className={styles.cards}>{group.map(a=><article className={styles.card} key={a.slug}><PublicFeatureVisual kind={articleKind(a)}/><small>{readingTime(a)} min read</small><h3><a href={"/academy/"+a.slug}>{a.title}</a></h3><p>{a.summary}</p></article>)}</div></section>:null;})}{!visible.length&&<p>No matching lessons. Try a different keyword or category.</p>}</>;
}
