package application.delivery;

import domain.common.Location;
import domain.delivery.CourierOffers;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.delivery.DispatchQueue;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;
import technicalservices.persistence.InMemoryCourierRepository;
import technicalservices.persistence.InMemoryOrderRepository;
import technicalservices.persistence.InMemoryRestaurantRepository;

import java.util.List;

// A courier is offered one order at a time, and either takes it or goes off duty.
public final class RespondToOfferTest {
    private RespondToOfferTest() {}

    public static void main(String[] args) {
        var orders = new InMemoryOrderRepository();
        var couriers = new InMemoryCourierRepository();
        var restaurants = new InMemoryRestaurantRepository();
        var queue = new DispatchQueue();
        var offers = new CourierOffers();
        restaurants.add(new Restaurant("Boustan", RestaurantStatus.OPEN, List.of(), new Location(45.4971, -73.5789)));
        couriers.add(new CourierProfile("near@example.com", new Location(45.4958, -73.5792), CourierState.IDLE));
        couriers.add(new CourierProfile("middle@example.com", new Location(45.5017, -73.5673), CourierState.IDLE));
        couriers.add(new CourierProfile("far@example.com", new Location(45.5081, -73.5542), CourierState.IDLE));
        var dispatcher = new AutomaticDispatch(orders, couriers, queue, restaurants, offers);
        var respond = new RespondToOffer(orders, couriers, offers, dispatcher);

        long first = readyOrder(orders);
        check(dispatcher.dispatch(first).status() == AutomaticDispatch.Status.OFFERED, "a ready order is offered");
        check(offers.orderFor("near@example.com") == first, "the nearest courier gets the offer");
        check(respond.accept("middle@example.com").reason().equals("You have no order offer."),
                "a courier without an offer cannot accept");
        check(respond.accept("near@example.com").orderId() == first, "the offered courier accepts");
        check(couriers.findByAccountEmail("near@example.com").state() == CourierState.ASSIGNED
                && couriers.findByAccountEmail("near@example.com").assignedOrderId() == first,
                "accepting moves the courier to assigned");
        check(offers.orderFor("near@example.com") == null, "the accepted offer is gone");

        long second = readyOrder(orders);
        dispatcher.dispatch(second);
        check(offers.orderFor("middle@example.com") == second, "the next nearest idle courier gets the second order");
        check(respond.decline("middle@example.com").orderId() == second, "the offered courier declines");
        check(couriers.findByAccountEmail("middle@example.com").state() == CourierState.OFFLINE,
                "declining takes the courier off duty");
        check(offers.orderFor("far@example.com") == second, "the declined order goes to another idle courier");

        respond.decline("far@example.com");
        check(queue.contains(second), "with no idle courier left, the declined order waits in the dispatch queue");
        check(!offers.isOffered(second), "a queued order is not offered to anyone");
        System.out.println("RespondToOfferTest passed");
    }

    private static long readyOrder(InMemoryOrderRepository orders) {
        Order order = new Order(orders.nextId(), "customer@example.com", "Boustan",
                List.of(new OrderLine("Fries", 1, 499)), OrderState.READY);
        orders.save(order);
        return order.id();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
