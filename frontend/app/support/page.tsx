import PublicResource from "../components/PublicResource";
import { createPublicMetadata } from "../seo";

const summary = "Find the right next step for account access, a missing subscription, data deletion or a simulator outage.";
export const metadata = createPublicMetadata("StoxSim support", summary, "/support");
export default function Page() {
  return <PublicResource title="StoxSim support" summary={summary}>
    <section><h2>I cannot sign in</h2><p>For a password account, use <a href="/forgot-password">password recovery</a> with the registered email address. Check spam for the reset message. If you registered with Google, use the same Google account on the sign-in screen.</p></section>
    <section><h2>I paid but the plan is missing</h2><p>Check the account you signed in with and the receipt from Razorpay or Google Play. Before retrying a payment, check its status with the provider. Email support with the provider, purchase date, plan and transaction reference. Redact unrelated details from any screenshot.</p></section>
    <section><h2>A price or service looks wrong</h2><p>Check the exchange, currency, quote timestamp and market session. A last-traded price can remain visible while a market is closed. Check <a href="/status">service status</a> if several pages fail, then <a href="/contact">contact support</a> with the instrument and time.</p></section>
    <section><h2>Privacy and account deletion</h2><p>See the <a href="/delete-account">account deletion instructions</a> for the in-app steps and the contact route if you have lost access.</p></section>
  </PublicResource>;
}
