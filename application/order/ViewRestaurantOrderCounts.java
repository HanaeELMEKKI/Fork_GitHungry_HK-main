package application.order;

import domain.order.Order;
import domain.order.PreparationQueue;
import technicalservices.persistence.Database;
import technicalservices.persistence.OrderRepository;
import technicalservices.persistence.RestaurantRepository;

import java.util.List;
import java.util.Objects;
import java.util.Set;

// Read-only ORD summary. Preparation waiting and courier dispatch waiting are separate queues.
public final class ViewRestaurantOrderCounts {
    private final OrderRepository orders;
    private final PreparationQueue preparationQueue;
    private final RestaurantRepository restaurants;

    public ViewRestaurantOrderCounts(OrderRepository orders, PreparationQueue preparationQueue,
                                     RestaurantRepository restaurants) {
        this.orders = Objects.requireNonNull(orders);
        this.preparationQueue = Objects.requireNonNull(preparationQueue);
        this.restaurants = Objects.requireNonNull(restaurants);
    }

    public static ViewRestaurantOrderCounts shared() {
        Database db = Database.getInstance();
        return new ViewRestaurantOrderCounts(db.orders(), db.preparationQueue(), db.restaurants());
    }

    public List<RestaurantOrderCounts> view() {
        synchronized (orders) {
            return restaurants.findAll().stream().map(restaurant -> count(restaurant.name())).toList();
        }
    }

    private RestaurantOrderCounts count(String restaurantId) {
        Set<Long> waiting = Set.copyOf(preparationQueue.orders(restaurantId));
        int queued = 0, preparing = 0, ready = 0;
        for (Order order : orders.findByRestaurant(restaurantId)) {
            switch (order.state()) {
                case ACCEPTED -> { if (waiting.contains(order.id())) queued++; }
                case PREPARING -> preparing++;
                case READY -> ready++;
                default -> { }
            }
        }
        return new RestaurantOrderCounts(restaurantId, queued, preparing, ready);
    }

    public record RestaurantOrderCounts(String restaurantId, int queued, int preparing, int ready) {}
}
