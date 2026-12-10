import PublicResource from "../components/PublicResource";
import PublicFeatureVisual from "../components/PublicFeatureVisual";
import styles from "../components/Education.module.css";
import {createPublicMetadata} from "../seo";
import {calculators} from "./models";
const summary="Free financial calculators for SIP, compound interest, CAGR, position sizing, risk-to-reward and trading profit and loss. Explore assumptions, worked examples and interactive charts.";
export const metadata=createPublicMetadata("Free financial calculators",summary,"/calculators");
export default function Calculators(){return <PublicResource title="Financial calculators" summary={summary}><div className={styles.cards}>{calculators.map(c=><article className={styles.card} key={c.slug}><PublicFeatureVisual kind={c.slug==="risk-to-reward"?"payoff":"bars"}/><h2><a href={"/calculators/"+c.slug}>{c.title}</a></h2><p>{c.summary}</p></article>)}</div><p>All amounts are in rupees. Each tool explains its assumptions and includes an example you can check by hand. Inputs are calculated in your browser; shared links explicitly include input values.</p></PublicResource>}
