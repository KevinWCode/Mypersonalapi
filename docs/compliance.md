# Launch compliance checklist (1.0)

_Checked against the Rework app on 1 January 2027 (rework branch after PR #58 and #59, plus this PR)._

The 20 items come from a generic list written for websites and online shops. This app has no account, no server, no
payments, no ads, no analytics and no email list, and it keeps everything on the phone. Because of that, about half of
the items don't apply. Where one doesn't apply, the reason is given so it can be checked again if that ever changes
(for example if paid features or an account are added).

**Status key:** ✅ done · 🔧 done in this PR · ⏳ waiting on Kevin · ➖ doesn't apply

| # | Item | Status | What the app does / why not |
|---|------|--------|-----------------------------|
| 1 | Privacy policy | 🔧 | `docs/privacy.md` plus a Privacy and terms card in Settings (Health Connect's "privacy policy" link opens it). This PR adds a summary box at the top, who is responsible, the legal basis (Art. 6(1)(b), plus Art. 9(2)(a) for health data), retention, your rights, notifications, and the fact that journal text is never stored. No contact email yet (Kevin, 2027-01-02: leave it out for now); the store listing's details apply. |
| 2 | Terms of service | 🔧 | New `docs/terms.md`: key points box, 13+, **not medical advice / not a medical device**, personal use, ownership, free, "as is", limitation of liability (keeps consumer rights), law of England and Wales. Linked from Settings. England and Wales confirmed by Kevin (2027-01-01). No contact section until an email is chosen. |
| 3 | Refund policy | ➖ | The app is free, with no purchases or subscriptions. If paid features come, this becomes a blocker. Google Play's refund rules would then apply, plus a short policy. |
| 4 | Cookie policy | ➖ | No cookies, pixels or trackers. The page keeps settings (theme, Labs, first run done) in the app's own on-phone storage, which nothing outside reads. The privacy policy says so. |
| 5 | Cookie consent banner | ➖ | Nothing to consent to: no non-essential cookies or tracking. A banner would be a false signal. |
| 6 | Form consents | ✅ | Nothing is pre-granted. Health Connect and usage access are each asked for on their own, with the reason shown, and "Skip for now" works. Nothing is bundled and there is no marketing opt-in. Feedback opens the user's own email app, where they see the message before sending. Notifications are asked for once and can be switched off per type. |
| 7 | Collect only needed data | ✅ | Each Health Connect type is used: sleep, steps, heart rate, resting HR and HRV, and workouts feed quests and vitals; SpO2 shows on History. Usage access counts minutes only. Journal text is counted and never stored. Optional sources (GitHub, Alpaca, PC server) stay off until the user adds keys. No name, email, age or location is asked for. |
| 8 | Audit third-party SDKs | 🔧 | Libraries: AndroidX (core, appcompat, activity, lifecycle, work) and the Health Connect client. No analytics, ad or crash SDKs. Network calls: GitHub and Alpaca only with the user's own keys, and the PC server only if turned on. **This PR removes the last automatic third-party call:** the fonts were loaded from Google Fonts and are now built into the app (`assets/fonts.css`). |
| 9 | Remove dark patterns | ✅ | Checked: first run can be skipped, reminders back off by themselves and can be turned off, the social media pause offers "I'm done for today" and "Continue anyway" with equal weight, deleting is one typed word and no harder than setting up, there are no fake timers or shaming copy, and bad days say "it doesn't cost XP". |
| 10 | No hidden fees | ➖ | Free, no in-app purchases. |
| 11 | No fake reviews | ➖ in app / ⏳ store | The app shows no reviews or testimonials. For the store: don't post reviews from the developer's own accounts or pay for reviews. Closed testers review only if they want to. |
| 12 | No unsupported claims | 🔧 | The app's copy makes no health-outcome claims. This PR adds "not medical advice" to the first screen, the Settings card and the terms. Store listing copy (not written yet) should follow the same rule: no "proven", "improves your health", "#1". |
| 13 | Alt text | ✅ | Decorative icons are `aria-hidden`. Chart bars are focusable, each with a spoken summary. Vitals and quests show their numbers as text. There are no content images without a text alternative. |
| 14 | Colour contrast | ✅ | Measured for the three default themes (WCAG 2.1): body text 13 to 17.6:1, muted text 6.3 to 8.3:1, accent 6.2 to 8.8:1, warning 5.1 to 10:1 on cards. The large gold "Great day" heading on Daylight is 4.2:1 (large-text minimum 3:1). Day grades never rely on colour alone: each has an icon, a title and reasons. |
| 15 | Keyboard navigation | 🔧 | All controls are real buttons, inputs and links. This PR adds a visible focus ring everywhere (keyboards, switch access), and Android Back now closes a level-up or recap card and steps back through the first-run screens. "Skip to content" doesn't apply to a phone app with a tab bar. |
| 16 | Business details | ⏳ | A phone app doesn't need a website footer, but Google Play needs a developer name and contact email on the listing (and an address only if registered as a "trader" selling in the EU; a free app with no income is normally a non-trader). Contact email left out for now (Kevin, 2027-01-02). When chosen, add it to the policy and terms (marked with comments) and to Feedback (PR #57). |
| 17 | Age consent for kids | 🔧 | Not directed at children. The terms say 13+, and the privacy policy says the app isn't for under-13s. No age gate is needed because no personal data reaches us. In Play Console, set the target age to 13 and over (not "Designed for families"). |
| 18 | Unsubscribe link | ➖ email / ✅ notifications | No emails are ever sent. The equivalent is notifications, and each kind (reminders, warnings, morning card and recap) has its own switch in Settings > Reminders, plus Android's per-channel settings. |
| 19 | License stock images | 🔧 | No stock images or icon packs: the icons, portraits, crest and app icon are original. This PR adds `docs/licenses.md` for the fonts now bundled (SIL OFL 1.1) and the Apache 2.0 libraries, linked from Settings. |
| 20 | Data deletion | ✅ | Settings > Backup > Advanced > Delete all my data (type DELETE) wipes everything on the phone. There's no account, so re-authentication and a web request form don't apply: there is no copy at our end to delete. |

## Still needed before the store listing

1. **Contact email**: left out for now. Google Play requires one on the listing before publishing; then add it to the policy, terms and Feedback (PR #57).
2. **App name** (and the permanent package name).
3. Play Console forms, filled in to match this: Data safety (data collected: health and fitness, app activity, processed on device only, nothing shared), the Health Connect declaration (each permission and its use, as in the privacy table), target audience 13+, no ads.
4. Host the policy at a stable URL: the GitHub page for `docs/privacy.md` on the default branch works, as long as the repository stays public.
