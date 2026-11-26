# D8: Command pattern

Requirements: a permission check on every restaurant command (Task.22) and a shared place to record state changes (**R-ORD-05**, Task.23/24).

A restaurant action is an immutable command object. `AcceptOrder` carries the restaurant name and order ID, implements `RestaurantOrderCommand`, and adds the accepted order to its queue after a successful transition. `RestaurantOrderInvoker` checks the input, runs the permission hook, hides orders belonging to another restaurant, and saves the result. Its state-change listener receives the old and new order exactly once after a successful action. Failed actions do not update storage, queues or the listener. `RejectOrder` requires a reason and uses the same runner. `StartPreparing` checks and removes only the head of the queue. `MarkReady` uses the same runner without copying the shared checks into its endpoint.

We considered separate static use cases like `PlaceOrder`. They fit a small application, but each new restaurant action would need the same ownership, permission and event code. Commands let the server submit an action while the invoker handles those shared steps. The tradeoff is an extra interface and runner.

`RestaurantOrderInvokerTest` checks permission denial, ownership hiding, all input errors and concurrent acceptance. The default runner currently has an empty permission hook and listener because sessions, event IDs and console output belong to other team tasks. The supplied restaurant name is not authenticated yet. Those tasks can provide the hooks through the constructor; the ownership check is already enforced.

![Command class diagram](command.svg)

Source: [command.drawio](command.drawio). Open it in draw.io (diagrams.net) to edit the UML classes and connectors. PNG and SVG copies are included for the report and also contain the editable diagram.

To export after editing, use **File → Export as → PNG** or **SVG**. Select **Include a copy of my diagram** to keep the export editable.
