# Restaurant order API

Send `application/x-www-form-urlencoded` POST requests. All actions use `restaurant-name` and `order-id`.

| Endpoint | Action | Extra fields |
|---|---|---|
| `/api/orders/accept` | PLACED → ACCEPTED, then enter the FIFO queue | None |
| `/api/orders/reject` | PLACED → REJECTED, no queue entry | `reason` (required) |
| `/api/orders/prepare` | ACCEPTED → PREPARING, head of queue only | None |
| `/api/orders/ready` | PREPARING → READY, available for pickup | None |

Success: `{"ok":true,"orderId":"1","state":"accepted"}`. Rejection also returns `rejectionReason`. An order belonging to another restaurant returns `Order was not found.` on `order-id`.

Business validation errors return HTTP 200 with `{"ok":false,"errors":[{"field":"reason","message":"A rejection reason is required."}]}`, matching the existing place/cancel API. Malformed form encoding returns 400, other HTTP methods return 405 with `Allow: POST`, and bodies over 16 KiB return 413. These transport errors also return JSON. Extra path segments return 404.

Preparation removes the head from the waiting queue, so the next accepted order can start. The queue sets the sequence only; it does not limit capacity. Paused restaurants can prepare and mark ready orders already in flight. Ready orders stay in the repository and can be found by restaurant and filtered by `OrderState.READY` for pickup. Delivery itself is outside this phase.

The restaurant name still comes from the form. Task.3/5/22 must connect it to the authenticated session. `RestaurantOrderInvoker` supplies permission and state-change hooks for the team's work. The frontend connection is Task.26.

Run the tests from the repository root with `./mvnw test` (or `python3 test/run_tests.py`). Start the server with:

```sh
./mvnw spring-boot:run          # Windows: mvnw.cmd spring-boot:run
```
