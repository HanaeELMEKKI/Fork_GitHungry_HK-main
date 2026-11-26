package application.delivery;

import application.order.MarkReady;
import application.order.RestaurantOrderInvoker;
import domain.common.Location;
import domain.delivery.CourierOffers;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.delivery.DispatchQueue;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.order.PreparationQueue;
import technicalservices.persistence.InMemoryCourierRepository;
import technicalservices.persistence.InMemoryOrderRepository;
import technicalservices.persistence.InMemoryRestaurantRepository;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

// Exercises the ORD post-persistence callback and DLV's assignment/queue safeguards.
public final class AutomaticDispatchTest {
    private AutomaticDispatchTest() {}

    public static void main(String[] args) {
        assignsOnceAfterSuccessfulReadyTransition();
        queuesWhenNoCourierIsAvailable();
        System.out.println("AutomaticDispatchTest passed");
    }

    private static void assignsOnceAfterSuccessfulReadyTransition() {
        var orders = new InMemoryOrderRepository();
        var couriers = new InMemoryCourierRepository();
        var queue = new DispatchQueue();
        var offers = new CourierOffers();
        couriers.add(new CourierProfile("courier@example.com", new Location(45.50, -73.57), CourierState.IDLE));
        Order preparing = order(orders, OrderState.PREPARING);
        orders.save(preparing);
        var dispatcher = new AutomaticDispatch(orders, couriers, queue, new InMemoryRestaurantRepository(), offers);
        var calls = new AtomicInteger();
        var invoker = new RestaurantOrderInvoker(orders, new PreparationQueue(), command -> List.of(), (before, after) -> {
            if (before.state() != OrderState.READY && after.state() == OrderState.READY) {
                calls.incrementAndGet();
                dispatcher.dispatch(after.id());
            }
        });

        check(invoker.execute(new MarkReady("Boustan", Long.toString(preparing.id()))).errors().isEmpty(), "preparing order becomes ready");
        check(orders.findById(preparing.id()).state() == OrderState.READY, "READY state was persisted before dispatch");
        check(calls.get() == 1, "one successful READY transition triggers DLV once");
        check(offers.orderFor("courier@example.com").equals(preparing.id()), "DLV offered the order to its idle courier");
        check(couriers.findByAccountEmail("courier@example.com").state() == CourierState.IDLE, "an offer leaves the courier idle until they accept");
        check(!invoker.execute(new MarkReady("Boustan", Long.toString(preparing.id()))).errors().isEmpty(), "repeated READY is rejected");
        check(calls.get() == 1, "repeated READY does not initiate another dispatch");
    }

    private static void queuesWhenNoCourierIsAvailable() {
        var orders = new InMemoryOrderRepository();
        var couriers = new InMemoryCourierRepository();
        var queue = new DispatchQueue();
        var offers = new CourierOffers();
        Order ready = order(orders, OrderState.READY);
        orders.save(ready);
        var dispatch = new AutomaticDispatch(orders, couriers, queue, new InMemoryRestaurantRepository(), offers);
        check(dispatch.dispatch(ready.id()).status() == AutomaticDispatch.Status.QUEUED, "no available courier queues the ready order");
        check(queue.contains(ready.id()), "queued order is retained for later dispatch");
        check(dispatch.dispatch(ready.id()).status() == AutomaticDispatch.Status.QUEUED && queue.orderIds().size() == 1,
                "retry does not duplicate queue work");
    }

    private static Order order(InMemoryOrderRepository orders, OrderState state) {
        return new Order(orders.nextId(), "customer@example.com", "Boustan", List.of(new OrderLine("Pita", 1, 1000)), state);
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
