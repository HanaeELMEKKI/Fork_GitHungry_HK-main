package application.delivery;

import domain.delivery.CourierProfile;
import domain.order.Order;
import domain.order.OrderState;
import technicalservices.persistence.CourierRepository;
import technicalservices.persistence.Database;
import technicalservices.persistence.OrderRepository;

import java.util.Objects;

public final class ReassignOrder {
    private final OrderRepository orders;
    private final CourierRepository couriers;
    private final AutomaticDispatch dispatcher;

    public ReassignOrder(OrderRepository orders, CourierRepository couriers, AutomaticDispatch dispatcher) {
        this.orders = Objects.requireNonNull(orders);
        this.couriers = Objects.requireNonNull(couriers);
        this.dispatcher = Objects.requireNonNull(dispatcher);
    }

    public static ReassignOrder shared() {
        Database database = Database.getInstance();
        return new ReassignOrder(database.orders(), database.couriers(), AutomaticDispatch.shared());
    }

    public String reassign(long orderId) {
        synchronized (orders) {
            synchronized (couriers) {
                Order order = orders.findById(orderId);
                if (order == null) return "Order was not found.";
                if (order.state() != OrderState.READY) return "Only a ready order can be reassigned.";
                CourierProfile courier = courierHolding(orderId);
                if (courier == null) return "This order is not assigned to a courier.";
                if (!courier.isStalledFor(orderId)) return "Only an order stalled by an offline courier can be reassigned.";
                CourierProfile.Transition released = courier.releaseStalledAssignment(orderId);
                if (!released.errors().isEmpty()) return released.errors().get(0).message();
                if (!couriers.replace(courier, released.courier())) {
                    throw new IllegalStateException("Could not release the stalled order.");
                }
                dispatcher.dispatch(orderId);
                return null;
            }
        }
    }

    private CourierProfile courierHolding(long orderId) {
        for (CourierProfile courier : couriers.findAll()) {
            if (Long.valueOf(orderId).equals(courier.assignedOrderId())) return courier;
        }
        return null;
    }
}
