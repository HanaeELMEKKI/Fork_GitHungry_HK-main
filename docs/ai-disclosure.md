# D11: Luca's generative AI disclosure

I used OpenAI Codex to help implement my Phase II order backend tasks. It helped draft the code, tests, design-pattern explanations, UML sources, commit messages and pull request descriptions. The work was based on the team's existing code and `planning/README.md`.

| Tool | Purpose | Assisted work |
|---|---|---|
| OpenAI Codex | Code and test development | `OrderRepository`, `InMemoryOrderRepository`, `Orders`, changes to `PlaceOrder` and `CancelOrder`, `PreparationQueue`, `Order` and `OrderState`, the lifecycle state classes, `RestaurantOrderCommand`, `RestaurantOrderInvoker`, `AcceptOrder`, `RejectOrder`, `StartPreparing`, `MarkReady`, and changes to `RegistrationServer` |
| OpenAI Codex | Validation | Main-method tests for storage, transitions, FIFO order, restaurant ownership, rejection reasons, paused restaurants, concurrent requests and HTTP endpoints; the shared test runner; a standalone HTTP demo |
| OpenAI Codex | Report and review material | D7 and D8 justification text, rejected alternatives, draw.io sources, endpoint and demo notes, D11/D12 report drafts, and the task PR descriptions |

draw.io rendered the UML diagrams as PNG and SVG files. It is a diagram tool, not a generative AI tool. The final diagrams are editable `.drawio` files; PlantUML was used for an earlier version that was replaced. The codebase knowledge graph helped Codex find the existing classes, and GitHub tools were used to publish the branches and PRs.

Codex ran the checks: all 12 test classes passed, and the standalone server demo passed 16/16 checks. These checks do not replace my own review. I need to review the code and report text and be able to explain them before submission.
