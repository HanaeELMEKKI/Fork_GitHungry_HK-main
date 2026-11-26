package application.delivery;

import application.pricing.FinalizeDeliveredOrder;
import domain.common.Location;
import domain.delivery.CourierOffers;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.delivery.DispatchQueue;
import domain.delivery.HandoffRecord;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.pricing.FareCalculator;
import domain.pricing.PricingConfig;
import technicalservices.persistence.InMemoryBillingRepository;
import technicalservices.persistence.InMemoryCourierRepository;
import technicalservices.persistence.InMemoryDeliveryRepository;
import technicalservices.persistence.InMemoryOrderRepository;
import technicalservices.persistence.InMemoryRestaurantRepository;

import java.util.List;

// End-to-end DLV -> PRC coverage: billing follows a valid delivery exactly once.
public final class ConfirmDeliveryIntegrationTest {
    private static final PricingConfig PRICING = new PricingConfig(399, 200, 1500, 250);

    private ConfirmDeliveryIntegrationTest() {}

    public static void main(String[] args) {
        billsOnlyAfterSuccessfulDelivery();
        supportsSafeBillingRetry();
        System.out.println("ConfirmDeliveryIntegrationTest passed");
    }

    private static void billsOnlyAfterSuccessfulDelivery() {
        Fixture fixture = fixture();
        check(fixture.billing.findAll().isEmpty(), "ready, assignment, and pickup create no bill");
        check(new ConfirmPickup(fixture.orders, fixture.couriers, fixture.deliveries).confirm("courier@example.com", fixture.order.id()).confirmed(),
                "assigned courier confirms pickup");
        Order pickedUp = fixture.orders.findById(fixture.order.id());
        check(pickedUp.state() == OrderState.PICKED_UP && pickedUp.history().size() == 1,
                "pickup persists PICKED_UP with exactly one order event");
        check(pickedUp.history().get(0).fromState().equals("READY")
                && pickedUp.history().get(0).toState().equals("PICKED_UP"), "pickup event has the correct states");
        var carrying = fixture.couriers.findByAccountEmail("courier@example.com");
        check(carrying.state() == CourierState.CARRYING && carrying.history().size() == 1,
                "pickup records the existing courier event");
        check(fixture.billing.findAll().isEmpty(), "pickup creates no bill");

        ConfirmDelivery delivery = delivery(fixture);
        check(!delivery.confirm("other@example.com", fixture.order.id()).confirmed(), "wrong courier is refused");
        check(fixture.orders.findById(fixture.order.id()).equals(pickedUp)
                && fixture.couriers.findByAccountEmail("courier@example.com").equals(carrying),
                "invalid delivery changes neither snapshot nor history");
        check(fixture.billing.findAll().isEmpty(), "invalid delivery creates no bill");
        check(delivery.confirm("courier@example.com", fixture.order.id()).confirmed(), "carrying courier confirms delivery");
        check(fixture.orders.findById(fixture.order.id()).state() == OrderState.DELIVERED, "order is delivered");
        Order delivered = fixture.orders.findById(fixture.order.id());
        check(delivered.history().size() == 2 && delivered.history().get(0).equals(pickedUp.history().get(0))
                && delivered.history().get(1).fromState().equals("PICKED_UP")
                && delivered.history().get(1).toState().equals("DELIVERED"), "delivery adds only its own order event");
        check(fixture.couriers.findByAccountEmail("courier@example.com").state() == CourierState.IDLE,
                "delivery returns the courier to idle");
        check(fixture.billing.findAll().size() == 1, "one delivery creates one billing record");
        check(fixture.deliveries.findCompletedDeliveries().size() == 1
                && fixture.deliveries.findCompletedDeliveries().get(0).courierId().equals("courier@example.com"),
                "the delivering courier is recorded for their history");
        List<HandoffRecord> handoffs = fixture.deliveries.findHandoffsForOrder(fixture.order.id());
        check(handoffs.size() == 2 && handoffs.get(0).type() == HandoffRecord.Type.PICKUP
                && handoffs.get(1).type() == HandoffRecord.Type.DELIVERY,
                "the pickup and delivery handoffs are recorded with their times");
        check(fixture.billing.findByOrderId(fixture.order.id()).summary().fare().totalCents() == 1348,
                "PRC uses its configured fare rules");
        check(!delivery.confirm("courier@example.com", fixture.order.id()).confirmed(), "repeat delivery is refused");
        check(fixture.orders.findById(fixture.order.id()).equals(delivered), "repeat delivery adds no order event");
        check(fixture.deliveries.findCompletedDeliveries().size() == 1
                && fixture.deliveries.findHandoffsForOrder(fixture.order.id()).size() == 2,
                "repeat delivery adds no completion or handoff");
        check(fixture.billing.findAll().size() == 1, "repeat delivery does not duplicate billing");
        check(!fixture.pricing.finalizeOrder(fixture.order.id()).created(), "PRC retry returns its existing record");
        check(fixture.billing.findAll().size() == 1, "PRC retry does not duplicate ledger data");
    }

    private static void supportsSafeBillingRetry() {
        Fixture fixture = fixture();
        check(new ConfirmPickup(fixture.orders, fixture.couriers, fixture.deliveries).confirm("courier@example.com", fixture.order.id()).confirmed(), "pickup succeeds");
        FinalizeDeliveredOrder failing = new FinalizeDeliveredOrder(fixture.orders, new InMemoryBillingRepository(), order -> {
            throw new IllegalStateException("pricing unavailable");
        });
        try {
            new ConfirmDelivery(fixture.orders, fixture.couriers, new InMemoryDeliveryRepository(), failing, dispatcher(fixture)).confirm("courier@example.com", fixture.order.id());
            throw new AssertionError("billing failure is reported");
        } catch (IllegalStateException expected) {
            check(fixture.orders.findById(fixture.order.id()).state() == OrderState.DELIVERED,
                    "valid delivery remains recorded when PRC fails");
            check(fixture.billing.findAll().isEmpty(), "failed PRC operation writes no partial billing record");
        }
        Order delivered = fixture.orders.findById(fixture.order.id());
        check(fixture.pricing.finalizeOrder(fixture.order.id()).created(), "delivered order can be billed on retry");
        check(fixture.billing.findAll().size() == 1, "retry creates one complete record");
        check(fixture.orders.findById(fixture.order.id()).equals(delivered), "billing retry adds no order events");
    }

    private static ConfirmDelivery delivery(Fixture fixture) {
        return new ConfirmDelivery(fixture.orders, fixture.couriers, fixture.deliveries, fixture.pricing, dispatcher(fixture));
    }

    private static AutomaticDispatch dispatcher(Fixture fixture) {
        return new AutomaticDispatch(fixture.orders, fixture.couriers, new DispatchQueue(), new InMemoryRestaurantRepository(), new CourierOffers());
    }

    private static Fixture fixture() {
        InMemoryOrderRepository orders = new InMemoryOrderRepository();
        Order order = new Order(orders.nextId(), "customer@example.com", "Boustan",
                List.of(new OrderLine("Fries", 1, 499)), OrderState.READY);
        orders.save(order);
        InMemoryCourierRepository couriers = new InMemoryCourierRepository();
        check(couriers.add(new CourierProfile("courier@example.com", new Location(45.50, -73.57),
                CourierState.ASSIGNED, order.id(), List.of())), "courier is seeded assigned");
        InMemoryBillingRepository billing = new InMemoryBillingRepository();
        InMemoryDeliveryRepository deliveries = new InMemoryDeliveryRepository();
        FinalizeDeliveredOrder pricing = new FinalizeDeliveredOrder(orders, billing,
                value -> FareCalculator.from(PRICING).price(value.lines()));
        return new Fixture(orders, couriers, deliveries, billing, pricing, order);
    }

    private record Fixture(InMemoryOrderRepository orders, InMemoryCourierRepository couriers,
                           InMemoryDeliveryRepository deliveries,
                           InMemoryBillingRepository billing, FinalizeDeliveredOrder pricing, Order order) {}
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
