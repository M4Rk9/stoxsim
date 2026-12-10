import { notFound } from "next/navigation";
import { headers } from "next/headers";
import PublicResource from "../../components/PublicResource";
import { createPublicMetadata, SITE_URL } from "../../seo";
import articles from "../articles.json";

type Props = { params: Promise<{slug: string}> };
async function lesson({params}: Props) {
  const {slug} = await params;
  return articles.find(a => a.slug === slug) ?? notFound();
}
export async function generateMetadata(props: Props) {
  const a = await lesson(props);
  return createPublicMetadata(a.title, a.summary, "/academy/" + a.slug);
}
export default async function Article(props: Props) {
  const a = await lesson(props);
  const schema = {"@context":"https://schema.org", "@type":"Article", headline:a.title, description:a.summary,
    articleSection:a.topic, citation:a.source[1], mainEntityOfPage:new URL("/academy/" + a.slug, SITE_URL).href,
    publisher:{"@id":"https://stoxsim.com/#organization"}};
  return <PublicResource title={a.title} summary={a.summary}>
    <script nonce={(await headers()).get("x-nonce") ?? undefined} type="application/ld+json" dangerouslySetInnerHTML={{__html:JSON.stringify(schema).replace(/</g,"\\u003c")}}/>
    <article aria-label={a.topic}>{a.sections.map(s => <section key={s.heading}><h2>{s.heading}</h2><p>{s.text}</p></section>)}</article>
    <section><h2>Further reading</h2><a href={a.source[1]}>{a.source[0]}</a>
    <p>For financial education. Worked examples are hypothetical and exclude costs unless stated. They do not constitute personal investment advice.</p>
    <p><a href="/contact">Report a correction</a> · <a href="/academy">All Academy lessons</a></p></section>
  </PublicResource>;
}
