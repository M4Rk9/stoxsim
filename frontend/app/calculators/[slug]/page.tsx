import { notFound } from "next/navigation";
import PublicResource from "../../components/PublicResource";
import { createPublicMetadata } from "../../seo";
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
    <CalculatorForm key={c.slug} slug={c.slug}/>
    <section><h2>Calculation and assumptions</h2><p>{c.method}</p></section>
    <section><h2>Worked example</h2><p>{c.example}</p><p><a href={"/academy/" + c.lesson}>Read the related Academy lesson</a></p></section>
    <p>For educational use. Results illustrate your inputs and do not predict returns or recommend a trade.</p>
  </PublicResource>;
}
