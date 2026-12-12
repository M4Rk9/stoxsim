import type {Listing} from "../lib/research-insights";
export default function NewsSourceLinks({item}:{item:Listing}){
 const query=item.exchange+" "+item.symbol+" stock company news";
 const news="https://news.google.com/search?"+new URLSearchParams({q:query});
 const filings=item.marketRegion==="INDIA"?(item.exchange==="BSE"?"https://www.bseindia.com/corporates/ann.html":"https://www.nseindia.com/companies-listing/corporate-filings-announcements"):"https://www.sec.gov/edgar/search/";
 return <aside aria-label="External news sources"><h3>Find current reporting at its source</h3><p>The embedded feed is not available for this selection. These links open independent sources; StoxSim does not retrieve or republish their articles.</p><ul><li><a href={news} target="_blank" rel="noopener noreferrer" referrerPolicy="no-referrer">Search current news for {item.symbol} on Google News</a></li><li><a href={filings} target="_blank" rel="noopener noreferrer" referrerPolicy="no-referrer">{item.marketRegion==="INDIA"?"Exchange corporate announcements":"SEC EDGAR company filings"}</a></li></ul></aside>
}
