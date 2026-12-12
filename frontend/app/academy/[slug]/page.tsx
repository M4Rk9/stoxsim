import { notFound } from "next/navigation";
import { headers } from "next/headers";
import PublicResource from "../../components/PublicResource";
import EditorialCover from "../EditorialCover";
import covers from "../covers.json";
import { Bars, Timeline } from "../../components/EducationVisual";
import styles from "../../components/Education.module.css";
import { createPublicMetadata, SITE_URL } from "../../seo";
import {articles,readingTime} from "../catalog";
type Props={params:Promise<{slug:string}>};
async function lesson({params}:Props){const {slug}=await params;return articles.find(a=>a.slug===slug)??notFound();}
export async function generateMetadata(props:Props){const a=await lesson(props);return createPublicMetadata(a.title,a.summary,"/academy/"+a.slug);}
export default async function Article(props:Props){
 const a=await lesson(props);const url=new URL("/academy/"+a.slug,SITE_URL).href;
 const cover=covers[a.slug as keyof typeof covers];
 const schema={"@context":"https://schema.org","@type":"Article",headline:a.title,description:a.summary,articleSection:a.topic,...(cover?{image:cover.url}:{}),citation:a.source[1],mainEntityOfPage:url,publisher:{"@id":"https://stoxsim.com/#organization"}};
 const breadcrumb={"@context":"https://schema.org","@type":"BreadcrumbList",itemListElement:[{"@type":"ListItem",position:1,name:"Home",item:SITE_URL.href},{"@type":"ListItem",position:2,name:"Academy",item:new URL("/academy",SITE_URL).href},{"@type":"ListItem",position:3,name:a.title,item:url}]};
 const nonce=(await headers()).get("x-nonce")??undefined;
 const related=[...articles.filter(x=>x.slug!==a.slug&&x.topic===a.topic),...articles.filter(x=>x.slug!==a.slug&&x.topic!==a.topic)].slice(0,3);
 return <PublicResource title={a.title} summary={a.summary}>
 { [schema,breadcrumb].map(s=><script key={s["@type"]} nonce={nonce} type="application/ld+json" dangerouslySetInnerHTML={{__html:JSON.stringify(s).replace(/</g,"\\u003c")}}/>)}
 <nav aria-label="Breadcrumb"><a href="/">Home</a> / <a href="/academy">Academy</a> / <span>{a.topic}</span></nav>
 <p className={styles.muted}>{readingTime(a)} min read · StoxSim Academy{a.sourceChecked&&" · Sources checked "+a.sourceChecked}</p>
 <EditorialCover slug={a.slug} hero/>
 <nav className={styles.toc} aria-label="Table of contents"><strong>In this lesson</strong><ol>{a.sections.map((s,i)=><li key={s.heading}><a href={"#section-"+(i+1)}>{s.heading}</a></li>)}</ol></nav>
 <article aria-label={a.topic}>{a.sections.map((s,i)=><section key={s.heading} id={"section-"+(i+1)}><h2>{s.heading}</h2><p>{s.text}</p>{i===2&&a.visual&&(a.visual.kind==="bars"?<Bars {...a.visual}/>:<Timeline {...a.visual}/>)}</section>)}</article>
 <section><h2>Further reading</h2><a href={a.source[1]}>{a.source[0]}</a>{a.extraSources?.map(s=><p key={s[1]}><a href={s[1]}>{s[0]}</a></p>)}<p>For financial education. Worked examples are hypothetical and exclude costs unless stated. They do not constitute personal investment advice.</p><p><a href="/contact">Report a correction</a> · <a href="/academy">All Academy lessons</a></p></section>
 <section><h2>Put it into practice</h2><div className={styles.related}>{(a.related??["/calculators","/features/strategy-journal"]).map(href=><a key={href} href={href}>{href.startsWith("/academy/")?articles.find(x=>href.endsWith("/"+x.slug))?.title??"Related lesson":href.split("/").filter(Boolean).pop()?.replaceAll("-"," ")}</a>)}</div></section>
 <section><h2>Related lessons</h2><ul>{related.map(x=><li key={x.slug}><a href={"/academy/"+x.slug}>{x.title}</a></li>)}</ul></section>
 </PublicResource>
}
