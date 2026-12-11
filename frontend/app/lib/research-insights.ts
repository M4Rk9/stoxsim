export type MarketRegion = "INDIA" | "UNITED_STATES";
export type Listing = {marketRegion:MarketRegion;exchange:string;symbol:string;name?:string};
const india = ["NSE","BSE"];
const us = ["NASDAQ","NYSE","NYSE_ARCA","AMEX","CBOE"];
export function listing(region:MarketRegion,exchange:string,symbol:string):Listing|null {
 const normalized=symbol.trim().toUpperCase();
 return (region==="INDIA"?india:us).includes(exchange)&&/^[A-Z0-9&._-]{1,100}$/.test(normalized)?{marketRegion:region,exchange,symbol:normalized}:null;
}
export function newsPath(item:Listing){return ["instruments",item.marketRegion,item.exchange,item.symbol,"news"].map(encodeURIComponent).join("/");}
export function finwizHref(item:Listing){return "/finwiz?"+new URLSearchParams({marketRegion:item.marketRegion,exchange:item.exchange,symbol:item.symbol}).toString();}
export function safeNewsLink(value:string){try{const url=new URL(value);return url.protocol==="https:"&&!url.username&&!url.password?url.href:null;}catch{return null;}}
export type ReviewNote={reviewedAt?:string|null;plan?:{reviewOn?:string|null};createdAt?:string};
export function reviewStats(notes:ReviewNote[],today:string){const reviewed=notes.filter(n=>!!n.reviewedAt).length;const due=notes.filter(n=>!n.reviewedAt&&!!n.plan?.reviewOn&&n.plan.reviewOn<=today).length;return {total:notes.length,reviewed,due,open:notes.length-reviewed-due};}
export function expiryPayoff(kind:"CE"|"PE"|"FUT",direction:"OPEN_LONG"|"OPEN_SHORT",strike:number|null,entry:number,quantity:number,underlying:number){
 if(!Number.isFinite(entry)||entry<0||!Number.isFinite(quantity)||quantity<=0||!Number.isFinite(underlying)||underlying<0)return null;
 if(kind==="FUT")return (underlying-entry)*quantity*(direction==="OPEN_SHORT"?-1:1);
 if(direction!=="OPEN_LONG"||strike===null||!Number.isFinite(strike)||strike<0)return null;
 return ((kind==="CE"?Math.max(0,underlying-strike):Math.max(0,strike-underlying))-entry)*quantity;
}
export const researchPrompts = [
 {id:"evidence",label:"Challenge the evidence",question:"Explain how to evaluate evidence behind a stock research thesis. Distinguish facts from assumptions and identify missing information."},
 {id:"risk",label:"Stress-test the idea",question:"Explain how to assess concentration, drawdown and execution risk for a hypothetical paper trading strategy. Do not recommend a trade."},
 {id:"news",label:"Understand market news",question:"Explain how to assess a company news headline against primary disclosures, earnings expectations and cash flow. Do not infer facts about a specific event without evidence."},
] as const;
