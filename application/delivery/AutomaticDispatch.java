package application.delivery;

import domain.common.Location;
import domain.delivery.CourierOffers;
import domain.delivery.CourierProfile;
import domain.delivery.DispatchQueue;
import domain.delivery.DispatchRule;
import domain.order.Order;
import domain.order.OrderState;
import domain.restaurant.Restaurant;
import technicalservices.persistence.CourierRepository;
import technicalservices.persistence.Database;
import technicalservices.persistence.OrderRepository;
import technicalservices.persistence.RestaurantRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

// Application entry point used by ORD after its READY state transition has been persisted.
public final class AutomaticDispatch {
    private final OrderRepository orders;
    private final CourierRepository couriers;
    private final DispatchQueue queue;
    private final RestaurantRepository restaurants;
    private final CourierOffers offers;

    public AutomaticDispatch(OrderRepository orders, CourierRepository couriers, DispatchQueue queue,
                             RestaurantRepository restaurants, CourierOffers offers) {
        this.orders = Objects.requireNonNull(orders); this.couriers = Objects.requireNonNull(couriers); this.queue = Objects.requireNonNull(queue);
        this.restaurants = Objects.requireNonNull(restaurants);
        this.offers = Objects.requireNonNull(offers);
    }
    public static AutomaticDispatch shared() {
        Database database = Database.getInstance();
        return new AutomaticDispatch(database.orders(), database.couriers(), database.dispatchQueue(),
                database.restaurants(), database.courierOffers());
    }
    public Result dispatch(long orderId) {
        synchronized (orders) {
            synchronized (couriers) {
                Order order = orders.findById(orderId);
                if (order == null) throw new IllegalArgumentException("Order was not found for dispatch.");
                if (order.state() != OrderState.READY || alreadyAssigned(orderId) || offers.isOffered(orderId)) return Result.ignored();
                CourierProfile courier = nearestEligibleIdleCourier(order);
                if (courier == null) { queue.enqueue(orderId); return Result.queued(); }
                offers.offer(courier.courierId(), orderId);
                queue.remove(orderId);
                return Result.offered(courier.courierId());
            }
        }
    }

    /** Shared selection policy for normal dispatch and operator-initiated stalled-order reassignment. */
    CourierProfile nearestEligibleIdleCourier(Order order) {
        List<CourierProfile> available = new ArrayList<>();
        for (CourierProfile courier : couriers.findIdle()) {
            if (offers.orderFor(courier.courierId()) == null) available.add(courier);
        }
        Restaurant restaurant = restaurants.findByName(order.restaurantName());
        Location pickup = restaurant == null ? null : restaurant.location();
        return DispatchRule.nearest(available, pickup);
    }
    public void retryQueue() {
        for (long orderId : queue.orderIds()) {
            dispatch(orderId);
        }
    }
    private boolean alreadyAssigned(long orderId) { return couriers.findAll().stream().anyMatch(c -> Long.valueOf(orderId).equals(c.assignedOrderId())); }
    public record Result(Status status, String courierId) {
        static Result offered(String courierId) { return new Result(Status.OFFERED, courierId); }
        static Result queued() { return new Result(Status.QUEUED, null); }
        static Result ignored() { return new Result(Status.IGNORED, null); }
    }
    public enum Status { OFFERED, QUEUED, IGNORED }
}
