# Topic retrieval validation · 25 December 2026

**Decision — Keep the article reader as the default.** Monid TinyFish alone fell short on both [RFC coverage criteria](../topic-discovery-rfc.md#decision-rules). It supplied qualifying reporting on **5 of 10** topics against a target of seven. **Two** topics had a comparable event against a target of four. Continue with a matched gateway test before committing to a provider. See the [1.3 plan](../1.3.md).

## What ran

One fresh ten-topic series from 21:14:54 to 21:18:22 UTC. Eight queries were in Brazilian Portuguese with BR targeting and two in English with US targeting. The [manifest](topics.csv) fixes dates, expected occurrences and records. The earlier Copom and Pix discovery trial contributed no rows.

| Input | Observed result |
| --- | --- |
| A · Parallax ChatGPT | Untested. No connected debug device or authenticated app session in the workspace. |
| B · Monid TinyFish | 20 successful news calls, pages 0 and 1 per topic. 200 unique URLs. Median 10.07 seconds for both API calls per topic. |
| C · Monid SFT | 10 Reddit and 10 YouTube searches, all successful. Ten results each. Median 3.51 and 7.06 seconds per call respectively. |
| D · Paired merge | Untested. No matched A. The exploratory web replay from the two-topic trial is excluded. |

Monid reported **USD 0** on all 40 searches. Three schema and pricing checks preceded collection. The harness reserved each call before sending it, with no retries and a zero paid budget. The [call ledger](calls.csv) excludes publisher fetches. The 45-second HTTP timeout is a transport setting. No product latency ceiling was agreed. Serial fetch modeling gives a median 48.46 seconds per topic at 20, excluding human review. Three workers fetched articles during this run. A device test is needed to measure time to a usable screen.

## News coverage

The [ranked ledger](news.csv), [review rationales](review.csv) and [scorecard](scores.csv) use opaque link IDs. Raw bodies and social identities stay out of Git. Readable means extraction succeeded. Relevance, reporting origin and official records were examined separately. Event counts below require at least one attributable report.

| Topic | Readable at 5 / 10 / 20 | Events at 20 | Comparable / emerging / single | Coverage at 20 |
| --- | --- | ---: | --- | --- |
| Copom | 4 / 6 / 16 | 1 | 1 / 0 / 0 | Pass |
| São Paulo buses | 4 / 7 / 15 | 4 | 0 / 0 / 4 | Miss |
| Chip exports | 2 / 7 / 13 | 4 | 0 / 1 / 3 | Pass |
| Artemis II | 2 / 7 / 12 | 1 | 1 / 0 / 0 | Pass |
| Pix tax rumor | 4 / 8 / 18 | 1 | 0 / 1 / 0 | Pass |
| Brazilian tax reform | 5 / 10 / 16 | 3 | 0 / 1 / 2 | Pass |
| Pix rules | 5 / 9 / 17 | 3 | 0 / 0 / 3 | Miss |
| STF platform liability | 2 / 6 / 14 | 2 | 0 / 0 / 2 | Miss |
| Dengue vaccination | 5 / 9 / 15 | 4 | 0 / 0 / 4 | Miss |
| Amazon deforestation | 3 / 7 / 14 | 4 | 0 / 0 / 4 | Miss |

At depths 5, 10 and 20, respectively, 36, 76 and 150 URLs were readable. Topic passes rose from three to four to five. At 20, three of eight Portuguese cases and both English cases passed. Topic mix and sample size preclude a language comparison. Of 27 usable events, 22 had one credited reporting origin. Only Copom and Artemis reached three distinct publishers with independent contributions.

The host JVM ran the Android 1.2 extractor over HTTPS through the workspace proxy. The other 50 results included 20 extraction failures, eight restricted pages, eight HTTP 403s, four HTTP 402s, six URL or network errors, two PDFs and two rejected redirects. These outcomes reflect the host network and the reader together.

### Review decisions that matter

- **Copom.** Excluded a forecast. Counted the Broadcast survey, a [small-business analysis](https://revistapegn.globo.com/economia/noticia/2026/12/copom-mantem-selic-em-1375percent-como-a-decisao-afeta-as-pequenas-e-medias-empresas.ghtml) and [local reaction](https://otempo.com.br/economia/2026/12/9/em-ultima-reuniao-do-ano-copom-mantem-taxa-selic-em-13-75) separately for event coverage. All rely on one official decision for the rate.
- **Transport.** Six placements of the Estadão staffing report count once. UOL's unanswered request to SPTrans supplies no additional evidence for the change. Giving that request credit would move coverage to six topics and leave comparability at two. Separate the supplemental credit, 2026 spending and 2027 budget.
- **Chips and tax reform.** Counted independent analysis alongside reporting on the January H200 rule and on the December tax decree. The [CFR calculation](https://www.cfr.org/articles/new-ai-chip-export-policy-china-strategically-incoherent-and-unenforceable) adds context to the [AP report](https://apnews.com/article/nvidia-trump-china-ai-a34e9e21bdc132f32cc9a448f3026da4). If derivative analysis is excluded in both cases, three topics pass. Neither interpretation selects B.
- **Artemis and the rumor.** Counted observed liftoff and original interviews separately. Subsequent maneuvers did not count. Two g1 fact checks using the same expert count once. Revoking a reporting rule is separate from correcting a false tax claim.
- **Pix and STF.** Required explicit forum attribution and retained the September measures separately. Multiple copies of Agência Brasil added no origins. For the court, separated the June 2025 judgment and June 2026 appeals. A scheduled hearing or an individual vote supplies no additional final decision.
- **Dengue and forest.** Kept the municipal pilot, national rollout, state implementation and pause separate. The pause alone establishes no causation. Split DETER by reporting period and kept PRODES separate. Annual and interim observations cannot confirm each other.

**Critical records.** The first page contained the [ministry pilot guidance](https://www.gov.br/saude/pt-br/assuntos/noticias/2026/janeiro/ministerio-da-saude-inicia-estrategia-piloto-de-vacinacao-contra-a-dengue-com-imunizante-100-nacional) at 1 and [NASA launch release](https://nasa.gov/news-release/liftoff-nasa-launches-astronauts-on-historic-artemis-moon-mission) at 6. [INPE's annual release](https://www.gov.br/inpe/pt-br/assuntos/ultimas-noticias/brasil-alcanca-menores-taxas-de-desmatamento-da-serie-historica-na-amazonia-e-no-cerrado) appeared at 11 and [Receita's clarification](https://www.gov.br/receitafederal/pt-br/assuntos/noticias/2025/janeiro/receita-federal-alerta-cuidado-com-o-201cgolpe-da-cobranca-de-taxa-sobre-pix201d) at 17. The other eight targets in the manifest lacked a readable match. No paired displacement score is available. A separate PDF check of the court link returned 403. The ministry PDF concerned safety surveillance. Neither received credit.

## Social screening

Of 100 Reddit and 100 YouTube results, 56 and 70 fell within the requested windows. At five those counts were 29 and 39 of 50. Reddit used all-time relevance to accommodate historical cases. Both networks required local date checks. One in-window Pix Reddit body repeated. [Network counts](social.csv) measure screening of search metadata, post text and descriptions. Full video viewing, transcript verification and linked-source adjudication remain open.

Three tentative leads merited follow-up against B alone. Reddit surfaced São Paulo bus fleet age terms and the review process for vaccine adoption. YouTube surfaced accounting guidance CFC 1/2026. A post or title cannot establish any of these claims. This screen falls below the four-topic contribution threshold. Re-evaluate against both news inputs only after news viability is demonstrated.

**Limitations.** This is a single-reviewer screen. Rankings were known during review. Attribution is provisional and uses one principal occurrence per article. Grouping uncertain dependencies conservatively can undercount independent work. The run did not establish paid access, redistribution rights, mobile authentication, stability across days or live ChatGPT performance. Use a second blinded reviewer, explicit latency ceilings and matched calls in the next study. The [harness](../../../tools/retrieval/README.md) can check this snapshot offline.
