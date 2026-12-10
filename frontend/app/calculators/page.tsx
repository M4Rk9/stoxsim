import PublicResource from "../components/PublicResource";
import { createPublicMetadata } from "../seo";
import { calculators } from "./models";

const summary = "Explore how contributions, holding periods, prices and transaction costs affect an investment or a simulated trade.";
export const metadata = createPublicMetadata("Financial calculators", summary, "/calculators");
export default function Calculators() {
  return <PublicResource title="Financial calculators" summary={summary}>
    <ul>{calculators.map(c => <li key={c.slug}><a href={"/calculators/" + c.slug}>{c.title}</a><p>{c.summary}</p></li>)}</ul>
    <p>All amounts are in rupees. Each tool explains its assumptions and includes an example you can check by hand. Inputs are processed in your browser.</p>
  </PublicResource>;
}
