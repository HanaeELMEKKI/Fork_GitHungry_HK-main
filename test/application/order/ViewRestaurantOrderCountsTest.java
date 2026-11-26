package application.order;

import application.delivery.AutomaticDispatch;
import application.delivery.RespondToOffer;
import domain.common.Location;
import domain.delivery.CourierOffers;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.delivery.DispatchQueue;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.order.PreparationQueue;
import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;
import org.junit.jupiter.api.Test;
import technicalservices.persistence.InMemoryCourierRepository;
import technicalservices.persistence.InMemoryOrderRepository;
import technicalservices.persistence.InMemoryRestaurantRepository;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ViewRestaurantOrderCountsTest {
    private final InMemoryOrderRepository orders = new InMemoryOrderRepository();
    private final InMemoryRestaurantRepository restaurants = new InMemoryRestaurantRepository();
    private final PreparationQueue preparation = new PreparationQueue();
    private final ViewRestaurantOrderCounts query = new ViewRestaurantOrderCounts(orders, preparation, restaurants);

    @Test
    void countsOnlyPreparationMembersAndMatchingStatesWithoutMutation() {
        restaurants.add(new Restaurant("Kitchen", RestaurantStatus.OPEN, List.of()));
        restaurants.add(new Restaurant("Other", RestaurantStatus.PAUSED, List.of()));
        restaurants.add(new Restaurant("Empty", RestaurantStatus.CLOSED, List.of()));
        for (OrderState state : OrderState.values()) {
            Order order = save("Kitchen", state);
            if (state == OrderState.ACCEPTED) preparation.enqueue(order);
        }
        save("Kitchen", OrderState.ACCEPTED); // Accepted but absent from the actual preparation queue.
        Order other = save("Other", OrderState.ACCEPTED);
        preparation.enqueue(other);
        var before = orders.findByRestaurant("Kitchen");
        var beforeQueue = preparation.orders("Kitchen");
        var beforeRestaurants = restaurants.findAll();

        var result = query.view();
        assertEquals(List.of(new ViewRestaurantOrderCounts.RestaurantOrderCounts("Kitchen", 1, 1, 1),
                new ViewRestaurantOrderCounts.RestaurantOrderCounts("Other", 1, 0, 0),
                new ViewRestaurantOrderCounts.RestaurantOrderCounts("Empty", 0, 0, 0)), result);
        assertEquals(before, orders.findByRestaurant("Kitchen"));
        assertEquals(beforeQueue, preparation.orders("Kitchen"));
        assertEquals(beforeRestaurants, restaurants.findAll());
        assertThrows(UnsupportedOperationException.class, () -> result.clear());
        assertFalse(result.toString().contains("private-customer"));
    }

    @Test
    void readyIncludesOfferedAssignedAndDispatchWaitingOrdersExactlyOnce() {
        restaurants.add(new Restaurant("Kitchen", RestaurantStatus.OPEN, List.of()));
        var couriers = new InMemoryCourierRepository();
        var offers = new CourierOffers();
        var dispatchQueue = new DispatchQueue();
        for (String id : List.of("a@example.com", "b@example.com")) {
            couriers.add(new CourierProfile(id, new Location(45.5, -73.5), CourierState.IDLE));
        }
        var dispatcher = new AutomaticDispatch(orders, couriers, dispatchQueue, restaurants, offers);
        long assigned = save("Kitchen", OrderState.READY).id();
        dispatcher.dispatch(assigned);
        assertNull(new RespondToOffer(orders, couriers, offers, dispatcher).accept("a@example.com").reason());
        long offered = save("Kitchen", OrderState.READY).id();
        long waiting = save("Kitchen", OrderState.READY).id();
        dispatcher.dispatch(offered); dispatcher.dispatch(waiting);
        assertEquals(offered, offers.orderFor("b@example.com"));
        assertEquals(List.of(waiting), dispatchQueue.orderIds());
        var before = couriers.findAll();
        assertEquals(List.of(new ViewRestaurantOrderCounts.RestaurantOrderCounts("Kitchen", 0, 0, 3)), query.view());
        assertEquals(before, couriers.findAll());
        assertEquals(offered, offers.orderFor("b@example.com"));
        assertEquals(List.of(waiting), dispatchQueue.orderIds());
    }

    @Test
    void ignoresMissingQueueEntriesAndReflectsClearedData() {
        assertEquals(List.of(), query.view());
        restaurants.add(new Restaurant("Kitchen", RestaurantStatus.OPEN, List.of()));
        preparation.enqueue(save("Kitchen", OrderState.ACCEPTED));
        orders.clear();
        assertEquals(List.of(new ViewRestaurantOrderCounts.RestaurantOrderCounts("Kitchen", 0, 0, 0)), query.view());
        preparation.clear(); restaurants.clear();
        assertEquals(List.of(), query.view());
    }

    private Order save(String restaurant, OrderState state) {
        Order order = new Order(orders.nextId(), "private-customer@example.com", restaurant,
                List.of(new OrderLine("Item", 1, 100)), state, state == OrderState.REJECTED ? "No stock" : "");
        orders.save(order);
        return order;
    }
}
