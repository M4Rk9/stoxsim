import raw from "./articles.json";
export type Visual = {kind:"bars";title:string;unit:string;items:{label:string;value:number}[];note:string}|{kind:"timeline";title:string;items:{label:string;text:string}[];note:string};
export type Article = {slug:string;topic:string;title:string;summary:string;source:string[];sections:{heading:string;text:string}[];visual?:Visual;related?:string[];extraSources?:string[][];sourceChecked?:string};
export const articles = raw as Article[];
export const categories = ["Market history","Financial crises and crashes","Legendary trades and investors","Market fundamentals","Technical analysis","Fundamental analysis","Risk management","Trading psychology","Derivatives","Economics and monetary policy","Extraordinary company stories"];
export const readingTime=(a:Article)=>Math.max(1,Math.ceil(a.sections.map(s=>s.heading+" "+s.text).join(" ").trim().split(/\s+/).length/220));
export const articleKind=(a:Article)=>a.topic==="Technical analysis"?"candles":a.topic==="Derivatives"?"payoff":a.topic==="Financial crises and crashes"?"scenario":a.topic==="Market history"||a.topic==="Extraordinary company stories"?"news":"bars";
