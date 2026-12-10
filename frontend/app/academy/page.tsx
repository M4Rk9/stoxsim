import PublicResource from "../components/PublicResource";
import { createPublicMetadata } from "../seo";
import AcademyCatalogue from "./AcademyCatalogue";
const summary="Free financial education: explore market history, famous trades, crashes, investing fundamentals, technical analysis, risk and derivatives through source-linked lessons and worked examples.";
export const metadata=createPublicMetadata("StoxSim Academy — Learn the Stock Market",summary,"/academy");
export default function Academy(){return <PublicResource title="StoxSim Academy" summary={summary}><p>Explore the stories behind the markets, learn a concept, then practise it with virtual money. Read every lesson without an account. Pair an example with a <a href="/calculators">financial calculator</a> or explore <a href="/features/scenario-lab">Scenario Lab</a>.</p><AcademyCatalogue/></PublicResource>}
