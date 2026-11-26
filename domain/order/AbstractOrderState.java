package domain.order;

import java.util.Locale;

// Gives state objects the shared error response for a forbidden transition. The message says what the
// order has to be for the command to work, so the user can tell why it was refused.
abstract class AbstractOrderState implements OrderLifecycleState {
    protected abstract OrderState state();
    protected abstract boolean allows(OrderState target);

    @Override
    public final OrderError transitionError(OrderState target) {
        if (target != null && allows(target)) return null;
        if (finished()) {
            return new OrderError("state", "This order is already " + name(state()) + " and can no longer change.");
        }
        if (target == null) {
            return new OrderError("state", "A new order state is required.");
        }
        String message = switch (target) {
            case ACCEPTED -> "Only a placed order can be accepted.";
            case REJECTED -> "Only a placed order can be rejected.";
            case CANCELLED -> "Only a placed order can be cancelled.";
            case PREPARING -> "Only an accepted order can start preparing.";
            case READY -> "Only an order being prepared can be marked ready.";
            case PICKED_UP -> "Only a ready order can be picked up.";
            case DELIVERED -> "Only a picked-up order can be delivered.";
            case REFUNDED -> "Only a delivered order can be refunded.";
            default -> "Order cannot move from " + name(state()) + " to " + name(target) + ".";
        };
        return new OrderError("state", message);
    }

    // Refunded, rejected and cancelled orders allow no more changes
    private boolean finished() {
        for (OrderState next : OrderState.values()) {
            if (allows(next)) return false;
        }
        return true;
    }

    private static String name(OrderState state) {
        return state.name().toLowerCase(Locale.ROOT);
    }
}
