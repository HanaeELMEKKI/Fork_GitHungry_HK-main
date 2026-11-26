# Order backend demo

Verified on October 14, 2026: **12 test classes pass** and **16/16 standalone HTTP checks pass**.

Run `./mvnw test` (Windows: `mvnw.cmd test`) from the repository root; `python3 test/run_tests.py` does the same. It compiles the Java sources and runs the JUnit tests and each main-method test, including the HTTP tests that start a local server.

For the live demo, start the server as described in [the API contract](restaurant-order-api.md). Use a customer order with restaurant `Boustan`, item `Fries`, quantity `1`, and unit price `499` cents.

The standalone demo checked these requests:

| Step | Result |
|---|---|
| Place two orders | Both PLACED |
| Accept the second, then the first | Both ACCEPTED; second is queue head |
| Prepare the first out of turn | Queue error; no change |
| Mark the second ready before preparation | State error; no change |
| Prepare and mark the second ready | PREPARING → READY |
| Prepare and mark the first ready | PREPARING → READY |
| Place another order, reject without a reason | Reason error; order stays PLACED |
| Reject with `Kitchen is closed` | REJECTED; reason is returned and stored |
| Place and cancel an order as its customer | CANCELLED |
| Accept the cancelled order | State error; it stays CANCELLED |

For the Q&A:

- Storage is in `OrderRepository`, with an in-memory adapter. It keeps immutable order snapshots and prevents stale updates. It does not persist after a server restart.
- State objects define legal transitions once. `Order.transitionTo` creates the next snapshot or returns errors.
- Restaurant actions are commands. Their invoker checks ownership, runs the permission hook, updates storage and the queue under shared locks, then calls the state-change listener.
- The queue follows acceptance order, not order ID. Starting preparation removes the head. It only sets the sequence and has no capacity limit.
- Paused restaurants can prepare and mark ready existing orders. They still cannot receive new orders through `PlaceOrder`.
- READY orders stay in the repository for pickup lookup. Delivery is outside this phase.

The session-based permission check, event IDs, console output and frontend wiring belong to other team tasks. The hooks and endpoint contract are ready for those connections. Client-supplied pricing is also unchanged and belongs to Task.29.
