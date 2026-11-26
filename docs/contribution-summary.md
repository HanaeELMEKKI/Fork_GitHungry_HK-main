# D12: Luca's Phase II contribution

Draft for review before the team report is submitted.

My contribution covers order storage and the restaurant order backend. I worked on storing orders, keeping a FIFO preparation queue for each restaurant, accepting or rejecting placed orders, starting preparation in queue order, and marking orders ready for pickup. The work also includes the State and Command patterns, their explanations and UML diagrams, tests, endpoint notes and a full order demo. I used OpenAI Codex to help produce and check this work, as described in [my AI disclosure](ai-disclosure.md).

| Task | Contribution | Pull request |
|---|---|---|
| Task.30 | Shared order repository; placement and cancellation use it | [#29](https://github.com/1mshy/SOEN343_GitHungry_HK/pull/29) |
| D7 | State objects, legal transitions, justification and UML | [#30](https://github.com/1mshy/SOEN343_GitHungry_HK/pull/30) |
| Task.16 | Separate FIFO preparation queues with no capacity limit | [#31](https://github.com/1mshy/SOEN343_GitHungry_HK/pull/31) |
| D8 | Command runner, ownership checks, permission/event hooks, justification and UML | [#32](https://github.com/1mshy/SOEN343_GitHungry_HK/pull/32) |
| Task.15 | Accept/reject endpoints and stored rejection reasons | [#33](https://github.com/1mshy/SOEN343_GitHungry_HK/pull/33) |
| Task.17 | Prepare endpoint, head-of-queue rule and paused restaurant support | [#34](https://github.com/1mshy/SOEN343_GitHungry_HK/pull/34) |
| Task.18 | Ready endpoint, pickup lookup and full HTTP demo | [#35](https://github.com/1mshy/SOEN343_GitHungry_HK/pull/35) |
| D11 | AI-use disclosure for the report | [#35](https://github.com/1mshy/SOEN343_GitHungry_HK/pull/35) |
| D12 | This contribution summary | [#35](https://github.com/1mshy/SOEN343_GitHungry_HK/pull/35) |

Codex ran all 12 main-method test classes and a standalone demo with 16/16 checks passing. The seven implementation tasks each have one branch, one commit and one PR. Both report sections are included with Task.18 in #35. The seven PRs are stacked in the order above and are awaiting review; this summary does not claim they have been merged or tagged for submission.

For report assembly, the pattern explanations and diagram sources/images are in `docs/design-patterns/`. The endpoint contract is in [restaurant-order-api.md](restaurant-order-api.md), and the demo and Q&A notes are in [order-demo.md](order-demo.md). The new code uses `domain.order`, `application.order` and `technicalservices.persistence`; the server remains in `technicalservices.web`.

The database adapter, authenticated sessions, event IDs, console output, client pricing and frontend wiring remain with the other assigned team tasks. The in-memory adapter, hooks and endpoint contract support those connections. I still need to review and understand the implementation before the lab demo.
