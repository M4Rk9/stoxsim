# Public site deployment and AdSense review

## What the audit found

The homepage doubles as registration and login. The original public learning routes explained simulator features, while the workspace required an account. The sitemap listed nine pages with one fixed last-modified date. Robots already allowed public pages and advertised the sitemap. The production web proxy forwards requests to Next.js and the application sets a nonce-based content security policy.

The repository had a direct Google seller entry in `frontend/public/ads.txt` and no web ad script. This release uses passive publisher verification and makes zero ad requests across all screens. There is no ad consent prompt because no advertising technology runs. Keep Auto ads and any CDN-injected ad code disabled. The publisher ID must match the operator's AdSense account.

## Deploy and verify

- [ ] Review the 15 lessons against their linked readings, reproduce the worked examples, and check the support mailbox. Record editorial sign-off on the PR. Report corrections via the public Contact page.
- [ ] Check the PR build, typecheck, browser tests and existing integration checks. Merge, build the production candidate from that commit, then deploy the same image SHA using the existing production workflow.
- [ ] In a fresh signed-out browser, follow home → Academy → lesson and home → calculators → result on desktop and mobile. Disable JavaScript and confirm the lesson, headings, sources, examples and calculator assumptions remain readable. Try the skip link, keyboard-only calculation and an invalid stop.
- [ ] At the apex HTTPS domain fetch `/robots.txt`, `/sitemap.xml` and `/ads.txt`. Confirm 200 responses and the correct content types, seller ID and production URLs. Check that www redirects to the apex and invalid article and calculator URLs return 404.
- [ ] Check a public lesson through URL Inspection in the verified Search Console domain property. Compare the fetched page with the signed-out page. Confirm the canonical and indexability, then submit `https://stoxsim.com/sitemap.xml`. Check discovery and indexing reports for unexpected exclusions.
- [ ] Verify the pricing, login, signup, billing, error, empty and loading screens in browser network tools. Confirm no Google ad script, ad frame, advertising cookie or ad request. Check CDN/tag-manager settings separately from the repository. Smoke-test the normal login and checkout flows with the existing approved test procedure.

## Request review

- [ ] In AdSense → Sites select stoxsim.com. Match the verification meta tag or ads.txt record with the account, verify ownership and check Policy Center for any other issues.
- [ ] When the deployed content is accessible and the above checks pass, request review in that site entry. Monitor the status and respond to specific findings. Google decides approval.
- [ ] Before any future ad activation, select individually reviewed article inventory, update privacy and cookie disclosures, and implement and test the appropriate certified CMP, refusal and withdrawal flows for the audiences served. Revalidate route transitions and ensure no code persists onto account, transactional, low-content or error screens.

## References

- [Google Publisher Policies](https://support.google.com/adsense/answer/10502938)
- [Screens without publisher content](https://support.google.com/publisherpolicies/answer/11112688)
- [AdSense site verification and review](https://support.google.com/adsense/answer/12131223)
- [Google consent management requirements](https://support.google.com/adsense/answer/13554116)
- [Google Search Console sitemap submission](https://developers.google.com/search/docs/crawling-indexing/sitemaps/build-sitemap)

