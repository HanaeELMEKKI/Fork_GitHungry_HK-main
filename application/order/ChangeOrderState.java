package application.order;

import application.security.AuthorizationResult;
import application.security.PermissionService;
import application.security.ResourceTarget;
import application.delivery.AutomaticDispatch;
import domain.order.Order;
import domain.order.OrderError;
import domain.order.OrderState;
import domain.reg.Action;

import java.util.List;

// Runs one customer cancellation or restaurant action on a stored order for a signed-in account.
public final class ChangeOrderState {

    private ChangeOrderState() {}

    // Exactly one applies: refusal when the account may not act on the order, notFound when the order
    // is not at the requested restaurant, otherwise result
    public record Outcome(AuthorizationResult refusal, boolean notFound, PlaceOrder.Result result) {}

    // restaurantName may be empty; reason is used only to reject
    public static Outcome run(String email, Action action, long id, String restaurantName, String reason) {
        // Keep authorization, execution and the returned transition snapshot together.
        synchronized (Orders.repository()) {
            PermissionService permissions = PermissionService.shared();
            AuthorizationResult permission = permissions.authorize(email, action, ResourceTarget.order(id));
            if (!permission.allowed()) return new Outcome(permission, false, null);
            Order order = Orders.repository().findById(id);
            if (!restaurantName.isEmpty() && !restaurantName.equals(order.restaurantName())) {
                return new Outcome(null, true, null);
            }
            if (action == Action.CANCEL_ORDER) {
                return new Outcome(null, false, CancelOrder.cancel(email, Long.toString(id)));
            }
            RestaurantOrderCommand command = switch (action) {
                case ACCEPT_ORDER -> new AcceptOrder(order.restaurantName(), Long.toString(id));
                case REJECT_ORDER -> new RejectOrder(order.restaurantName(), Long.toString(id), reason);
                case START_PREPARING -> new StartPreparing(order.restaurantName(), Long.toString(id));
                case MARK_READY -> new MarkReady(order.restaurantName(), Long.toString(id));
                default -> throw new IllegalArgumentException("Unknown restaurant action.");
            };
            RestaurantOrderInvoker invoker = new RestaurantOrderInvoker(Orders.repository(), Orders.queue(),
                    ignored -> {
                        AuthorizationResult check = permissions.authorize(email, action, ResourceTarget.order(id));
                        return check.allowed() ? List.of() : List.of(new OrderError("permission", check.reason()));
                    }, (before, after) -> {
                        if (before.state() != OrderState.READY && after.state() == OrderState.READY) {
                            AutomaticDispatch.shared().dispatch(after.id());
                        }
                    });
            return new Outcome(null, false, invoker.execute(command));
        }
    }
}
