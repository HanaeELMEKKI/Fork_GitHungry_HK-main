package application.delivery;

import domain.delivery.CourierState;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import technicalservices.persistence.Database;

import java.util.List;

// A delivered order frees its courier, and R-DLV-04 retries the dispatch queue whenever a courier becomes idle.
public final class DeliveryRetriesQueueTest {
    private DeliveryRetriesQueueTest() {}

    public static void main(String[] args) {
        Database database = Database.getInstance();
        String courier = "courier@demo.example";
        check(Couriers.goOffDuty("courier.two@demo.example").errors().isEmpty(), "only one courier stays on duty");

        long delivered = readyOrder(database);
        AutomaticDispatch.shared().dispatch(delivered);
        check(RespondToOffer.shared().accept(courier).reason() == null, "the courier accepts the first order");
        long waiting = readyOrder(database);
        AutomaticDispatch.shared().dispatch(waiting);
        check(database.dispatchQueue().contains(waiting), "the second order waits because the only courier is busy");

        check(ConfirmPickup.shared().confirm(courier, delivered).confirmed(), "the courier picks up the first order");
        check(ConfirmDelivery.shared().confirm(courier, delivered).confirmed(), "the courier delivers the first order");
        check(database.orders().findById(delivered).state() == OrderState.DELIVERED, "the order is delivered");
        check(database.couriers().findByAccountEmail(courier).state() == CourierState.IDLE, "the courier is idle again");
        check(database.courierOffers().orderFor(courier) == waiting, "the waiting order is offered to the freed courier");
        check(database.dispatchQueue().orderIds().isEmpty(), "the dispatch queue is empty");
        System.out.println("DeliveryRetriesQueueTest passed");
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
