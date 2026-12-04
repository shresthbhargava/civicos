# CivicOS direction review: a bridge between citizens and government

Date: 2026-12-04. Status: approved 2026-12-04. Remove the photo code and the demo report workflow; start with Delhi.

## Your goal

Tell a citizen **who is responsible** for work that is not being done, and **how to complain to the real authority**. No photo feature.

## What fits and what does not

| Part we have | Fit | Suggestion |
|---|---|---|
| Search: problem to department, hierarchy, laws, portal link | Strong, this is the core | Keep and improve. Portal links are unverified and need checking |
| RTI draft generator | Strong | Keep as a follow-up step |
| Sign in, privacy, rate limits | Useful | Keep |
| Demo reports, demo officers, work queue | Weak. A complaint filed here reaches no government body | Replace with "track my own complaint" |
| Four made-up wards and automatic routing | The idea fits, the data does not | Replace with real areas, or drop until real boundaries are sourced |
| Photo upload (stage 4, unfinished) | Not wanted | Remove |
| Named officials | Hidden, because the stored names were out of date | Show a name only with a source and a checked date |

## Suggested product: three steps for the citizen

1. **Who is responsible.** Pick the problem and the area. See the authority, the post that answers for it, why it is their job, and who is above them.
2. **How to complain.** The official portal, helpline or app, with a link and a "last checked" date. A ready-to-copy complaint text. What to keep as proof of filing.
3. **Follow up.** The citizen saves the reference number the government gave them. CivicOS shows when a reply is overdue and drafts the appeal or an RTI application.

CivicOS guides and drafts. The citizen submits on the official channel. I found no public way for a third-party app to file complaints for them (one search, so not conclusive).

## Rules that keep it trustworthy

- Every responsibility and channel entry has a source link and a checked date. Old entries are marked.
- Name the post first. Name a person only when verified.
- Say "responsible for", never "to blame for".
- Say plainly that CivicOS is not a government service.

## Start small

One city (suggested: Delhi, where the map already points) and five problems: roads, garbage, water, drainage, streetlights. A small correct directory is worth more than a large guessed one.

Channels to verify before listing any:

- CPGRAMS (pgportal.gov.in) is the central government portal. Local civic problems usually belong to city or state channels instead.
- Recent third-party reports say its time limit became 21 days, with an appeal within 30. Confirm on the official site: [one such report](https://www.postalstudy.in/2026/11/cga-issues-new-cpgrams-guidelines-21.html).
- The Municipal Corporation of Delhi has an [MCD 311 app](https://apps.apple.com/in/app/mcd-311/id1626991180).
- Delhi's 1076 helpline, public grievance portal and Jal Board channels: from general knowledge or not found. Not verified.

## Suggested order

| Phase | Work | Done when |
|---|---|---|
| 0 | Remove the photo code; hide the demo officer workflow | Tests pass without them |
| 1 | Make the website fast | Smaller first download, page appears without waiting for the server |
| 2 | Verified responsibility directory for Delhi | Five problems answered, each with sources |
| 3 | Complaint guide and ready-made text | A citizen can go from problem to official channel |
| 4 | My complaints: reference number, due date, appeal and RTI drafts | An overdue complaint shows the next step |

## Your decisions

1. Is the three-step product above what you mean by "bridge"?
2. Demo officer workflow: remove it (suggested), or keep it as a clearly labelled demonstration?
3. Which city first?
