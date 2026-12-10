import PublicResource from "../components/PublicResource";
import { createPublicMetadata } from "../seo";
import articles from "./articles.json";

const summary = "Learn how orders fill, accounts grow and risk accumulates. Each lesson works through a concrete example and links to further reading.";
export const metadata = createPublicMetadata("StoxSim Academy", summary, "/academy");
export default function Academy() {
  return <PublicResource title="StoxSim Academy" summary={summary}>
    <p>New to markets? Start with the order book, then follow a monthly investment through three purchases. For a practice session, pair a risk lesson with the <a href="/calculators">financial calculators</a>.</p>
    {Array.from(new Set(articles.map(a => a.topic))).map(topic => <section key={topic}><h2>{topic}</h2>
      <ul>{articles.filter(a => a.topic === topic).map(a => <li key={a.slug}><a href={"/academy/" + a.slug}>{a.title}</a><p>{a.summary}</p></li>)}</ul>
    </section>)}
  </PublicResource>;
}
