# WSL retrieval calibration · 25 December 2026

[Protocol](topic-discovery-rfc.md#8-retrieval-test-pilot-and-decision-criteria) · [Reproduction](../../tools/retrieval/README.md#wsl-diagnostic-for-copom-and-pix)

Search first, read the union of up to 20 links per provider, group likely copies, check event evidence and rank only the remaining matches. Show original records separately even if raw alternation would have discarded them.

## First ten results

Each count is a dated, readable match under the same event rules, counting overlapping articles once within the cutoff. A is Codex web on the fresh run and Android ChatGPT citations on the saved runs. B is TinyFish. D alternates the two lists. The filter takes up to ten readable links from D's first twenty. Curated considers both full inputs. A short list leaves missing slots empty. Official links occupy raw slots and earn no news credit even when verified. The private scorecard counts distinct records at each cutoff separately. Curated moves them to a separate section before filling the news slots.

| Run | Topic | A | B | D | Filter | Curated | Verified records |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Fresh | Copom | 2 | 4 | 4 | 6 | 10 | 1 |
| Fresh | Pix | 3 | 6 | 5 | 8 | 9 | 3 |
| Saved 1 | Copom | 3 | 4 | 3 | 7 | 10 | 1 |
| Saved 1 | Pix | 1 | 6 | 5 | 6 | 10 | 0 |
| Saved 2 | Copom | 3 | 4 | 4 | 7 | 10 | 1 |
| Saved 2 | Pix | 2 | 6 | 4 | 6 | 10 | 0 |
| Saved 3 | Copom | 3 | 4 | 3 | 7 | 10 | 1 |
| Saved 3 | Pix | 7 | 6 | 6 | 9 | 10 | 3 |

All four curated Pix lists put the three scoped events in their first three positions. All 60 first-ten placements from the saved rounds agreed with the earlier provisional event annotations. Repeated links count again in each trial. The examples informed development, including corrections to the rules for forecasts, minutes and mentions of the forum later in an article. This is an in-sample check.

## Limits and decisions

- Codex used two searches per topic with date, reaction and primary-source modifiers and selected relevant links in result order. The fresh comparison cannot measure Android gateway performance or establish a provider winner. One Monid inspection and four free calls returned 40 links at USD 0. Subscription usage is unknown.
- WSL checked 140 distinct URLs once across all runs. The reader extracted 75, failed extraction on 25, received 18 forbidden responses, skipped 11 PDFs, encountered 9 restricted pages, one missing page and one I/O failure. Fresh Copom yielded 20 readable pages from 35 candidates and Pix 19 from 36. This extra retrieval has latency and bandwidth costs. The [device readings](paired-s22-2026-12-25.md) remain separate.
- Screening uses publication metadata, then a complete date in the path or leading dateline, with inclusive windows. Handwritten Portuguese patterns match the specified actions. Same destinations or more than 72% overlap of the smaller set of at least 40 five-word shingles suggest copies. Different wording cannot establish independent origins. Results prioritize event coverage, publisher variety, date evidence and reciprocal ranks.
- The bank's public structured data confirmed meeting 283, IN 774 and Resolution 587. PDF extraction confirmed the November 26 forum slides. Lookups used fixed mappings and only ran for discovered records, with cached outcomes across rounds. The first two saved Pix rounds found none. Meeting aliases count once. These checks establish document identity and topic only.
- Keep the separate records and give every event a first slot before showing additional reports. Broader discovery needs general grouping, origin review and held-out tests. Neither Monid integration nor a default change is justified by this calibration.

## Generalization check

A subsequent diagnostic used two Codex web requests for each of the ten frozen topics, one for reporting and one with institution or event terms. We took the first ten HTTPS results per request without manually choosing publishers. The 165 distinct links yielded 85 readable pages. Only 34 had a publication date prefix within the requested window. This crude metadata count predates the government byline fix. It includes official pages and says nothing about reporting independence. Browser search results cannot stand in for gateway citations. The ten-topic paired qualification remains open.

### Android replay

A WSL harness passed the two saved lists per topic through the Android TopicSearch class as synthetic WebAnswer objects. It returned stored readable articles for normalized links, treated other responses as unavailable, and made no calls to either search provider. This produced 167 candidate positions after deduplication within each topic. Repeated links across topics count again.

| Frozen topic ID | Candidates | Dated reports before fallback | Dated reports with fallback |
| --- | ---: | ---: | ---: |
| copom | 16 | 6 | 6 |
| bus | 18 | 6 | 7 |
| chips | 17 | 5 | 5 |
| artemis | 15 | 2 | 2 |
| rumor | 17 | 0 | 0 |
| tax | 17 | 1 | 2 |
| pix | 18 | 3 | 4 |
| stf | 14 | 2 | 2 |
| dengue | 15 | 2 | 2 |
| forest | 20 | 4 | 4 |
| **Total** | **167** | **31** | **34** |

For the second pass, ten undated, readable pages outside the government domains were fetched again with the 2.0 extractor. Three had article-specific structured publication dates with unchanged extracted sentences. The fallback omits nested recommendations, conflicting dates and modification times. The remaining candidates included 70 government-domain positions, which can include inaccessible links. The 34 dated reports in this replay and 34 date prefixes in the earlier screen use different definitions. Neither measures whether each report matches the requested event. The rumor topic still has no dated reports. The same WSL setup also parsed ten entries from a captured Brazilian Google Trends feed.
