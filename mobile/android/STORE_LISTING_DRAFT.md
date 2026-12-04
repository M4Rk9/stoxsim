# StoxSim store listing

Review against the signed build before submission. This is copy and an asset
inventory, not evidence of Play Console completion or approval.

## App name

StoxSim

## Short description

Practise stock trading with virtual money and learn how markets work.

## Full description

Build your stock-market knowledge through practice with StoxSim.

Explore supported stocks and ETFs, follow a watchlist and place paper trades with
virtual money. Review simulated charges, orders, holdings and portfolio performance.
A guided journey helps you move from your first executed practice trade to learning
with Finwiz AI, exploring Scenario Lab and discovering missions and competitions.

- Learn concepts with Finwiz AI lessons and educational answers.
- Explore hypothetical portfolio changes in Scenario Lab, within available credits.
- Follow Learning Path missions and build an automatic daily visit streak.
- Choose whether to join supported competitions and private leagues.
- Manage your account, sessions and data through native account controls.

StoxSim is an educational simulator. It does not accept trading deposits, hold
securities or place real exchange orders. Simulated results do not predict real
returns. Market data availability varies; fallback virtual prices are labelled.
Finwiz answers are educational and may be inaccurate. Feature access depends on
your account plan. Where subscriptions are available, Google Play shows the local price and renewal terms before checkout. Manage renewals in Google Play.

## Asset and review inventory

| Item | Prepared source | Before upload |
| --- | --- | --- |
| App icon | `project/store_icon.png`; native launcher assets | Preview actual exported icon and confirm Console requirements |
| Screenshots | Native CI captures under `native-review/` in the device report artifact | Capture/review the signed candidate with test data, no email tokens or private balances; choose representative home/search/Finwiz/scenario screens |
| Feature graphic | `store/feature-graphic.svg`, rendered to opaque 1024×500 PNG | Review rendered copy against the candidate and current Console requirements |
| Privacy notice | https://stoxsim.com/privacy | Check live URL and actual data practices |
| Account deletion | https://stoxsim.com/delete-account | Verify live instructions and native deletion flow |
| Support | support.stoxsim@gmail.com | Confirm monitored mailbox |
| Reviewer access / Data safety / financial declarations | Existing launch checklist | Owner supplies actual Console answers/access; do not infer them from this draft |

## Release notes for 0.6.1

Restore verified subscriptions in Account settings. Existing subscribers can refresh access while new subscriptions are paused. This release also improves subscription availability checks.

## Reviewer walkthrough

Sign in with the verified, restricted learner credentials supplied in Play Console App access. Open Markets, choose an instrument and review a virtual trade. In Learn, open Finwiz, view an answer and use its report action. Open Account settings to inspect the plan and restore purchases. Provide a dedicated pre-entitled learner if premium access is in review. Review must not require a purchase, owner mailbox access or administrator credentials.

## Prepare the review assets

After `npm ci` in `frontend`, run from the repository root:

```bash
node mobile/android/render-store-assets.mjs
```

The output is in `mobile/android/generated/store-assets/`: feature graphic PNG,
512×512 icon PNG and this listing draft. CI publishes the same files in the
`android-store-review-assets-<candidate SHA>` artifact. Artwork is promotional
copy, not a screenshot of the app. Screenshot selection and final Console review
remain manual; no signing credential or upload permission is used by this script.
