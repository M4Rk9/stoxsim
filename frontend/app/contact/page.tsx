import PublicResource from "../components/PublicResource";
import { createPublicMetadata } from "../seo";

const summary = "Use the support mailbox for account questions, billing enquiries, privacy requests and corrections to educational content.";
export const metadata = createPublicMetadata("Contact StoxSim", summary, "/contact");
export default function Page() {
  return <PublicResource title="Contact StoxSim" summary={summary}>
    <section><h2>Email the operator</h2><p><a href="mailto:support.stoxsim@gmail.com">support.stoxsim@gmail.com</a></p><p>For an account issue, write from the address associated with your account. Include the page, approximate time and time zone, device, and what you expected to happen. Keep passwords, one-time codes, card numbers and API keys out of the message.</p></section>
    <section><h2>Suggest a correction</h2><p>Include the article or calculator URL, the passage or inputs concerned, and a source or calculation showing the discrepancy. For a calculator, include the displayed result so the issue can be reproduced.</p></section>
    <p><a href="/support">Find account and payment help</a> · <a href="/privacy">Read the privacy notice</a></p>
  </PublicResource>;
}
