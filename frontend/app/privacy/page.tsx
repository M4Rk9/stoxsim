import type { Metadata } from "next";
import LegalDocument from "../components/LegalDocument";
import { createPublicMetadata } from "../seo";

export const metadata: Metadata = createPublicMetadata(
  "Privacy Notice",
  "How StoxSim collects, uses, stores and protects personal data.",
  "/privacy",
);

export default function PrivacyPage() {
  return (
    <LegalDocument
      title="Privacy Notice"
      summary="This notice explains what personal data StoxSim handles, why it is needed, and the choices available to you."
      effectiveDate="10 December 2026"
    >
      <section>
        <h2>1. Who is responsible</h2>
        <p>
          StoxSim is operated from India by the owner of the StoxSim service. For privacy
          questions or requests, email <a href="mailto:support.stoxsim@gmail.com">support.stoxsim@gmail.com</a>.
        </p>
      </section>
      <section>
        <h2>2. Data we collect</h2>
        <ul>
          <li>Account data: display name, email address, password hash (if you set a password) and email-verification status.</li>
          <li>Optional Google sign-in: when you register with or link Google, we store its account identifier and the time it was linked. For new accounts, we use your verified Google email address; you choose a display name and accept our Terms and Privacy Notice. This applies to web and native Android sign-in. We do not store your Google password or request access to Gmail or Drive. Google processes your sign-in under its own privacy policy.</li>
          <li>Security data: session identifiers, user-agent details and account-security events.</li>
          <li>Simulator data: virtual accounts, watchlists, simulated orders, trades, holdings, ledger entries, saved scenarios and results, Scenario Lab credit usage, and saved weekly report snapshots.</li>
          <li>Learning data: XP, levels, check-in streaks, completed missions and unlocked achievements.</li>
          <li>Competition data: season entry values, percentage returns, valuation freshness and private-league memberships. Campus records include affiliation requests, review notes, membership roles, competition entries and moderation actions.</li>
          <li>Communication preferences: whether weekly reports are enabled and the delivery timezone you select.</li>
          <li>Product activity: your account ID, UTC day, first occurrence time and category of signed-in activity, stock research, watchlist additions, standard paper-order submissions/executions, successful Finwiz answers, completed Scenario Lab runs, Learning Path or Competitions visits, saved strategies and completed written reviews. We keep one marker per category per day. These activity markers contain no stock symbols, search text, Finwiz prompts, order payloads or session replay.</li>
          <li>Signup categories: broad referral source (direct, search, social, other referral or unknown), device category and email/Google registration method. These categories help compare research and return cohorts. We do not store referring URLs, campaign text or raw user-agent strings in this analytics record.</li>
          <li>Referral rewards record the invite code, qualification status and virtual credits. We use keyed identifiers derived from email and, when available, the Google account identifier to detect repeated referral claims. Inviting learners can see referral statuses and credits. Account identities are available to administrators who review claims.</li>
          <li>Technical data: service logs, request timing, IP-derived security signals and error diagnostics.</li>
          <li>Subscription data: the plan, provider references, verified payment and refund status, billing dates, and renewal or cancellation status. StoxSim supplies an opaque account identifier to Google Play to associate a purchase with your account. Google Play purchase tokens are encrypted on the server. Payment providers handle the information you provide at checkout.</li>
          <li>Finwiz reports include the selected answer, your report reason, an account reference and timestamps. Verified StoxSim administrators can review the answer and reason to investigate and improve safety.</li>
          <li>Communications you send to our support or privacy addresses.</li>
        </ul>
        <p>We do not ask for brokerage credentials, bank details or payment-card data.</p>
      </section>
      <section>
        <h2>3. Why we use it</h2>
        <ul>
          <li>Provide and secure your account and paper-trading portfolios.</li>
          <li>Send email verification, password-reset and essential security messages.</li>
          <li>Send optional weekly portfolio learning reports only when you explicitly enable them.</li>
          <li>Record educational progression and prevent duplicate mission or achievement awards.</li>
          <li>Operate optional learning competitions. When you opt in, your display name, entry-relative percentage return, join time and valuation freshness are visible in that season&apos;s standings. Private-league standings are visible only to league members.</li>
          <li>Verify and manage campus membership. Campus organizers and platform administrators can see your membership request, display name, email and affiliation note. Verified institution names and domains are searchable by signed-in users. Campus enrollment is optional and separate from global enrollment: only campus members and platform administrators can see your campus display name, percentage return, entry time and valuation freshness. Your portfolio balance stays private.</li>
          <li>Detect abuse, enforce rate limits, troubleshoot failures and protect the service.</li>
          <li>Meet legal obligations, respond to valid requests and establish or defend legal claims.</li>
          <li>Measure aggregate active learners, onboarding completion, feature usage and return-day retention to improve the learning experience. Product activity stays within StoxSim; no third-party analytics cookies are added.</li>
          <li>Improve reliability using aggregated or de-identified operational information.</li>
        </ul>
        <p>
          Registration requires your clear agreement to the Terms and consent to the processing
          needed to provide StoxSim. You may withdraw consent by deleting your account, although
          limited records may be retained where law or security requires it.
        </p>
      </section>
      <section>
        <h2>4. Sharing and service providers</h2>
        <p>The website publishes an AdSense seller record and account verification tag. Neither loads an advertisement or sets an advertising cookie. The public calculators process inputs in your browser. For browser storage details see the <a href="/cookies">Cookie Notice</a>.</p>
        <p>
          We use infrastructure, email-delivery, database, cache, logging and market-data providers
          to operate StoxSim. They receive only the information reasonably needed for their role.
          We may also disclose information when legally required, to protect users or the service,
          or as part of a business transfer with appropriate safeguards. We do not sell personal data.
        </p>
        <p>Website subscriptions are processed through Razorpay and Android purchases through Google Play. We and your provider exchange subscription references and status information to verify and manage access. We do not receive or store your payment card number.</p>
        <p>When Finwiz uses an external model, enabled AI providers may receive your question and the context needed to answer it, such as instrument data, educational context or excerpts from a reflection you explicitly choose to share. Depending on configuration, providers may include Google Gemini, Groq, Cloudflare Workers AI and OpenRouter and its model provider. Submitted answer reports are reviewed within StoxSim.</p>
      </section>
      <section>
        <h2>5. International processing</h2>
        <p>
          Some providers may process data outside your state or country. Where required, we use
          contractual and technical safeguards and assess applicable transfer restrictions.
        </p>
      </section>
      <section>
        <h2>6. Retention and security</h2>
        <p>
          Signup categories remain with your account, are included in your export and are deleted with your account. Product activity covers the latest 180 UTC dates and is removed in scheduled batches after expiry. It is included in your account export and deleted with your account.
          Campus requests and entries are included in your export and removed when you delete your account. You can cancel pending requests, leave your institution or withdraw from a competition; withdrawal is final for that competition. Withdrawn entry baselines remain stored while your account exists to prevent re-entry resets. Campus moderation actions remain with account references cleared on deletion.
          Referral fraud-prevention identifiers expire after 180 days. Deleting an account clears its referral code and account links. Opaque transaction and account references, timestamps and signed reward amounts are retained for ledger reconciliation.
          Finwiz reports are included in your account export for 90 days. They are removed by a scheduled cleanup after that period or when you delete your account.
          Account and simulator data is kept while your account is active. Security and backup
          records may remain for a limited period after deletion to protect the service and meet
          legal requirements. Passwords are stored as hashes, refresh tokens are hashed and rotated,
          and production traffic is intended to use HTTPS. No system can guarantee absolute security.
        </p>
      </section>
      <section>
        <h2>7. Your choices and rights</h2>
        <p>
          Account settings let you update your profile, change your password, review or revoke
          sessions, export your account data and request permanent deletion. Depending on applicable
          law, you may also request access, correction, erasure or grievance handling. Email
          <a href="mailto:support.stoxsim@gmail.com"> support.stoxsim@gmail.com</a> from your registered address.
          We may need to verify your identity before acting.
        </p>
        <p><a href="/delete-account">How to delete your StoxSim account and associated data</a>.</p>
      </section>
      <section>
        <h2>8. Children</h2>
        <p>
          StoxSim is not intended for anyone under 18 or below the age of legal majority where they
          live. Do not create an account for a child.
        </p>
      </section>
      <section>
        <h2>9. Changes</h2>
        <p>
          Material changes will be dated on this page and, when appropriate, communicated in the
          service or by email. A new consent may be requested when a change materially affects how
          personal data is used.
        </p>
      </section>
    </LegalDocument>
  );
}
