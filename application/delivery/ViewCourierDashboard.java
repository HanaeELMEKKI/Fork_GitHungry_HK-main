package application.delivery;

import domain.delivery.CourierOffers;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.order.Order;
import technicalservices.persistence.CourierRepository;
import technicalservices.persistence.Database;
import technicalservices.persistence.OrderRepository;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

// Read-only projection for an authenticated courier. No prices or other couriers' orders are returned.
public final class ViewCourierDashboard {
    private final OrderRepository orders;
    private final CourierRepository couriers;
    private final CourierOffers offers;

    public ViewCourierDashboard(OrderRepository orders, CourierRepository couriers, CourierOffers offers) {
        this.orders = Objects.requireNonNull(orders);
        this.couriers = Objects.requireNonNull(couriers);
        this.offers = Objects.requireNonNull(offers);
    }

    public static ViewCourierDashboard shared() {
        Database db = Database.getInstance();
        return new ViewCourierDashboard(db.orders(), db.couriers(), db.courierOffers());
    }

    // The controller supplies the session identity after checking its courier role.
    public Snapshot view(String authenticatedEmail) {
        synchronized (orders) {
            synchronized (couriers) {
                CourierProfile courier = couriers.findByAccountEmail(authenticatedEmail);
                if (courier == null) return null;
                return new Snapshot(courier.state().name().toLowerCase(Locale.ROOT),
                        courier.state() == CourierState.OFFLINE ? "OFF_DUTY" : "ON_DUTY",
                        order(offers.orderFor(courier.courierId()), false),
                        order(courier.assignedOrderId(), true));
            }
        }
    }

    private OrderDetails order(Long id, boolean assigned) {
        Order order = id == null ? null : orders.findById(id);
        if (order == null) return null;
        return new OrderDetails(Long.toString(order.id()), order.restaurantName(),
                order.state().name().toLowerCase(Locale.ROOT), assigned ? order.customerId() : null,
                order.lines().stream().map(line -> new Item(line.itemName(), line.quantity())).toList());
    }

    public record Snapshot(String courierState, String dutyStatus, OrderDetails offer, OrderDetails assignment) {}
    public record OrderDetails(String orderId, String restaurantName, String state, String customerId, List<Item> lines) {}
    public record Item(String itemName, int quantity) {}
}
