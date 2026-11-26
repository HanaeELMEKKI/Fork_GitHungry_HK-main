package application.delivery;

import domain.delivery.CourierOffers;
import domain.delivery.DispatchQueue;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import technicalservices.persistence.Database;

import java.util.List;

// R-DLV-04: an order no courier can take is queued, and retried whenever a courier becomes idle.
public final class DispatchQueueRetryTest {
    private DispatchQueueRetryTest() {}

    public static void main(String[] args) {
        Database database = Database.getInstance();
        DispatchQueue queue = database.dispatchQueue();
        CourierOffers offers = database.courierOffers();
        check(Couriers.goOffDuty("courier@demo.example").errors().isEmpty(), "first courier goes off duty");
        check(Couriers.goOffDuty("courier.two@demo.example").errors().isEmpty(), "second courier goes off duty");

        long first = readyOrder(database);
        long second = readyOrder(database);
        AutomaticDispatch.shared().dispatch(first);
        AutomaticDispatch.shared().dispatch(second);
        check(queue.orderIds().equals(List.of(first, second)), "with no idle courier, both orders wait in order");

        check(Couriers.goOnDuty("courier@demo.example").errors().isEmpty(), "first courier comes back on duty");
        check(offers.orderFor("courier@demo.example") == first, "the oldest queued order is offered to the idle courier");
        check(queue.orderIds().equals(List.of(second)), "the other order keeps waiting");

        check(Couriers.goOnDuty("courier.two@demo.example").errors().isEmpty(), "second courier comes back on duty");
        check(offers.orderFor("courier.two@demo.example") == second, "the next queued order is offered");
        check(queue.orderIds().isEmpty(), "the queue is empty once every order is offered");
        System.out.println("DispatchQueueRetryTest passed");
    }

    private static long readyOrder(Database database) {
        Order order = new Order(database.orders().nextId(), "customer@demo.example", "Boustan",
                List.of(new OrderLine("Fries", 1, 499)), OrderState.READY);
        database.orders().save(order);
        return order.id();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
