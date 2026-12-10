import { notFound } from "next/navigation";
import { headers } from "next/headers";
import PublicResource from "../../components/PublicResource";
import { createPublicMetadata, SITE_URL } from "../../seo";
import { calculators } from "../models";
import CalculatorForm from "../CalculatorForm";

type Props = {params: Promise<{slug: string}>};
async function model({params}: Props) {
  const {slug} = await params;
  return calculators.find(c => c.slug === slug) ?? notFound();
}
export async function generateMetadata(props: Props) {
  const c = await model(props);
  return createPublicMetadata(c.title, c.summary, "/calculators/" + c.slug);
}
export default async function Calculator(props: Props) {
  const c = await model(props);
  return <PublicResource title={c.title} summary={c.summary}>
    <script nonce={(await headers()).get("x-nonce")??undefined} type="application/ld+json" dangerouslySetInnerHTML={{__html:JSON.stringify({"@context":"https://schema.org","@type":"BreadcrumbList",itemListElement:[{"@type":"ListItem",position:1,name:"Home",item:SITE_URL.href},{"@type":"ListItem",position:2,name:"Calculators",item:new URL("/calculators",SITE_URL).href},{"@type":"ListItem",position:3,name:c.title,item:new URL("/calculators/"+c.slug,SITE_URL).href}]}).replace(/</g,"\\u003c")}}/>
    <CalculatorForm key={c.slug} slug={c.slug}/>
    <section><h2>Calculation and assumptions</h2><p>{c.method}</p></section>
    <section><h2>Worked example</h2><p>{c.example}</p><p><a href={"/academy/" + c.lesson}>Read the related Academy lesson</a></p></section>
    <section><h2>Frequently asked questions</h2><h3>Are the results guaranteed?</h3><p>No. The result uses only your inputs and the assumptions above. It does not predict market prices or account for additional costs unless entered.</p><h3>Can I practise this calculation?</h3><p>Read the related lesson or <a href="/paper-trading">explore virtual trading</a>. You can also <a href="/calculators">compare the other calculators</a> without creating an account.</p></section>
    <p>For educational use. Results illustrate your inputs and do not predict returns or recommend a trade.</p>
  </PublicResource>;
}
