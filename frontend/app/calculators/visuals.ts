import {calculators,calculate} from "./models";
export type Result=ReturnType<typeof calculate>;
export const initialInputs=(slug:string)=>Object.fromEntries(calculators.find(c=>c.slug===slug)!.fields.map(f=>[f.key,String(f.initial)]));
export function readConfiguration(slug:string,search:string){const inputs=initialInputs(slug);const q=new URLSearchParams(search);for(const key of Object.keys(inputs)){const value=q.get(key);if(value!==null&&value.length<=64)inputs[key]=value;}return inputs;}
export function configurationQuery(slug:string,inputs:Record<string,string>){const q=new URLSearchParams();for(const key of Object.keys(initialInputs(slug)))q.set(key,inputs[key]);return q.toString();}
export function breakdown(slug:string,result:Result){const v=result.values,n=result.value;switch(slug){
 case "sip":{const invested=v.deposit*v.years*12;return [{label:"Contributions",value:invested},{label:"Estimated growth",value:Math.max(0,n-invested)}];}
 case "compound-interest":return [{label:"Principal",value:v.principal},{label:"Estimated interest",value:Math.max(0,n-v.principal)}];
 case "cagr":return [{label:"Starting value",value:v.start},{label:"Ending value",value:v.end}];
 case "position-sizing":return [{label:"Cash available",value:v.cash},{label:"Position value",value:n*v.entry},{label:"Planned loss budget",value:v.equity*v.risk/100},{label:"Planned position loss",value:n*(v.entry-v.stop)}];
 case "risk-to-reward":return [{label:"Risk per share",value:Math.abs(v.entry-v.stop)},{label:"Reward per share",value:Math.abs(v.target-v.entry)}];
 case "trading-pnl":return [{label:"Gross P&L",value:(v.sell-v.buy)*v.quantity},{label:"Costs",value:-v.cost},{label:"Net P&L",value:n}];
 default:return [];
}}
export function growthSeries(slug:string,result:Result){if(!["sip","compound-interest"].includes(slug))return [];const v=result.values;const steps=Math.min(24,v.years);return Array.from({length:steps+1},(_,i)=>{const years=Math.round(i*v.years/steps);if(slug==="sip"){const m=years*12,r=v.rate/1200;return {year:years,value:r===0?v.deposit*m:v.deposit*Math.expm1(m*Math.log1p(r))/r};}return {year:years,value:v.principal*(1+v.rate/100)**years};});}
