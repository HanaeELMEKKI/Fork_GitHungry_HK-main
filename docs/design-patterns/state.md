# D7: State pattern

Requirement: **R-ORD-04**, legal order states and transitions.

Each order state has an object that decides which transition is allowed. `OrderState` delegates to that object, and `Order.transitionTo` returns either a new order snapshot or an `OrderError`. A placed order can be accepted, rejected with a reason, or cancelled. Accepted orders can start preparation, and preparing orders can become ready. Ready, rejected and cancelled orders are terminal. `CancelOrder` already uses this path; restaurant commands will use the same method. This keeps each rule in one place and stops callers from skipping a step.

We considered an enum with a switch in each use case. That would be shorter at first, but adding an action would mean copying the transition checks again. Separate state objects make the rules easier to find and test. The tradeoff is a few small classes.

`OrderStateTest` checks all 36 state pairs and confirms that failed transitions leave the original order unchanged. The public record constructor also supports restoring stored snapshots; application actions must use `transitionTo` for changes.

![State class diagram](state.svg)

Source: [state.drawio](state.drawio). Open it in draw.io (diagrams.net) to edit the UML classes and connectors. PNG and SVG copies are included for the report and also contain the editable diagram.

To export after editing, use **File → Export as → PNG** or **SVG**. Select **Include a copy of my diagram** to keep the export editable.
