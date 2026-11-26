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

public final class ReassignOrderTest {
    private ReassignOrderTest() {}

    public static void main(String[] args) {
        InMemoryOrderRepository orders = new InMemoryOrderRepository();
        InMemoryCourierRepository couriers = new InMemoryCourierRepository();
        InMemoryRestaurantRepository restaurants = new InMemoryRestaurantRepository();
        restaurants.add(new Restaurant("Boustan", RestaurantStatus.OPEN, List.of(), new Location(45.50, -73.58)));
        CourierOffers offers = new CourierOffers();
        DispatchQueue queue = new DispatchQueue();
        AutomaticDispatch dispatcher = new AutomaticDispatch(orders, couriers, queue, restaurants, offers);
        ReassignOrder operator = new ReassignOrder(orders, couriers, dispatcher);

        long preparing = save(orders, OrderState.PREPARING);
        long first = save(orders, OrderState.READY);
        long second = save(orders, OrderState.READY);
        couriers.add(stalled("gone@example.com", first));
        couriers.add(stalled("left@example.com", second));

        check(operator.reassign(preparing).equals("Only a ready order can be reassigned."), "a non-ready order is refused");

        check(operator.reassign(second) == null, "a stalled order is reassigned with no idle courier");
        check(queue.orderIds().equals(List.of(second)), "the order is queued when no idle courier exists");

        couriers.add(new CourierProfile("near@example.com", new Location(45.501, -73.579), CourierState.IDLE));
        couriers.add(new CourierProfile("far@example.com", new Location(45.60, -73.67), CourierState.IDLE));
        check(operator.reassign(first) == null, "a stalled order is reassigned");
        CourierProfile gone = couriers.findByAccountEmail("gone@example.com");
        check(gone.state() == CourierState.OFFLINE && gone.assignedOrderId() == null, "the offline courier releases the order");
        check(Long.valueOf(first).equals(offers.orderFor("near@example.com")), "the nearest idle courier is offered the order");
        check(couriers.findByAccountEmail("near@example.com").state() == CourierState.IDLE, "an offer does not assign the courier");

        System.out.println("ReassignOrderTest passed");
    }

    private static long save(InMemoryOrderRepository orders, OrderState state) {
        Order order = new Order(orders.nextId(), "customer@example.com", "Boustan", List.of(new OrderLine("Fries", 1, 499)), state);
        orders.save(order);
        return order.id();
    }

    private static CourierProfile stalled(String email, long orderId) {
        CourierProfile assigned = new CourierProfile(email, new Location(45.50, -73.57), CourierState.ASSIGNED, orderId, List.of());
        return assigned.goOffDuty().courier();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
