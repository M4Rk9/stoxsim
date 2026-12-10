import PublicResource from "../components/PublicResource";
import { createPublicMetadata } from "../seo";

const summary = "StoxSim is an independent educational market simulator operated from India. Learners can explore the Academy without an account or use a virtual portfolio to practise a decision.";
export const metadata = createPublicMetadata("About StoxSim", summary, "/about");
export default function Page() {
  return <PublicResource title="About StoxSim" summary={summary}>
    <section><h2>What a simulated result means</h2><p>A learner can record an entry price, a reason for buying and an exit condition, then revisit the outcome. Quotes may be delayed and simulated fills can simplify liquidity and charges. A gain in a practice account cannot establish what a broker could have executed.</p></section>
    <section><h2>How to read the Academy</h2><p>Each lesson names the source for the underlying concept and works through an illustrative calculation. Historical case studies distinguish documented events from fictional balance sheets. The public calculators state the assumptions behind each result.</p><p><a href="/academy">Browse the Academy</a> or <a href="/contact">send an editorial correction</a> with the lesson URL and the specific calculation or claim.</p></section>
  </PublicResource>;
}
