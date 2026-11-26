package application.delivery;

import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.delivery.HandoffRecord;
import domain.order.Order;
import domain.order.OrderState;
import technicalservices.persistence.CourierRepository;
import technicalservices.persistence.Database;
import technicalservices.persistence.DeliveryRepository;
import technicalservices.persistence.OrderRepository;

import java.time.Instant;
import java.util.Objects;

// DLV application operation: only the assigned courier can move into the carrying state,
// and only once the order is ready (R-ORD-04).
public final class ConfirmPickup {
    private final OrderRepository orders;
    private final CourierRepository couriers;
    private final DeliveryRepository deliveries;

    public ConfirmPickup(OrderRepository orders, CourierRepository couriers, DeliveryRepository deliveries) {
        this.orders = Objects.requireNonNull(orders);
        this.couriers = Objects.requireNonNull(couriers);
        this.deliveries = Objects.requireNonNull(deliveries);
    }

    public static ConfirmPickup shared() {
        Database database = Database.getInstance();
        return new ConfirmPickup(database.orders(), database.couriers(), database.deliveries());
    }

    public Result confirm(String courierEmail, long orderId) {
        synchronized (orders) {
            synchronized (couriers) {
                CourierProfile before = couriers.findByAccountEmail(courierEmail);
                Order order = orders.findById(orderId);
                // A missing order and someone else's order get the same answer
                if (before == null || order == null || !Long.valueOf(orderId).equals(before.assignedOrderId())) {
                    return Result.refused("This order is not assigned to you.");
                }
                if (before.state() == CourierState.CARRYING) return Result.refused("You already picked up this order.");
                if (order.state() != OrderState.READY) return Result.refused("The order is not ready for pickup yet.");
                CourierProfile.Transition transition = before.confirmPickup(orderId);
                if (!transition.errors().isEmpty()) return Result.refused(transition.errors().get(0).message());
                Order.Transition orderTransition = order.transitionTo(OrderState.PICKED_UP);
                if (!orderTransition.errors().isEmpty()) return Result.refused(orderTransition.errors().get(0).message());
                // Both transitions are validated under the same locks used for delivery confirmation.
                if (!orders.replace(order, orderTransition.order())) return Result.refused("Order changed. Try again.");
                if (!couriers.replace(before, transition.courier())) {
                    throw new IllegalStateException("Could not persist pickup confirmation.");
                }
                deliveries.saveHandoff(new HandoffRecord(orderId, before.courierId(), HandoffRecord.Type.PICKUP, Instant.now()));
                return Result.success();
            }
        }
    }

    // reason is null when the pickup was confirmed
    public record Result(boolean confirmed, String reason) {
        static Result success() { return new Result(true, null); }
        static Result refused(String reason) { return new Result(false, reason); }
    }
}
