package application.order;

import application.delivery.AutomaticDispatch;
import application.delivery.ConfirmDelivery;
import application.delivery.ConfirmPickup;
import application.pricing.FinalizeDeliveredOrder;
import domain.common.Location;
import domain.delivery.CourierOffers;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.delivery.DispatchQueue;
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

// Each refused command explains what the order or courier has to be first, so the output console shows why.
// Run from the repository root: python3 test/run_tests.py
public final class CommandValidationTest {

    private CommandValidationTest() {}

    public static void main(String[] args) {
        checkOrderMessages();
        checkPickupAndDelivery();
        checkPickupNeedsReadyOrder();
        System.out.println("CommandValidationTest passed");
    }

    private static void checkOrderMessages() {
        checkRefused(OrderState.PLACED, OrderState.PREPARING, "Only an accepted order can start preparing.");
        checkRefused(OrderState.PLACED, OrderState.READY, "Only an order being prepared can be marked ready.");
        checkRefused(OrderState.ACCEPTED, OrderState.ACCEPTED, "Only a placed order can be accepted.");
        checkRefused(OrderState.ACCEPTED, OrderState.REJECTED, "Only a placed order can be rejected.");
        checkRefused(OrderState.PREPARING, OrderState.CANCELLED, "Only a placed order can be cancelled.");
        checkRefused(OrderState.PREPARING, OrderState.PICKED_UP, "Only a ready order can be picked up.");
        checkRefused(OrderState.PREPARING, OrderState.DELIVERED, "Only a picked-up order can be delivered.");
        checkRefused(OrderState.PICKED_UP, OrderState.REFUNDED, "Only a delivered order can be refunded.");
        checkRefused(OrderState.DELIVERED, OrderState.CANCELLED, "Only a placed order can be cancelled.");
        checkRefused(OrderState.DELIVERED, OrderState.REJECTED, "Only a placed order can be rejected.");
        checkRefused(OrderState.REFUNDED, OrderState.DELIVERED, "This order is already refunded and can no longer change.");
        checkRefused(OrderState.CANCELLED, OrderState.ACCEPTED, "This order is already cancelled and can no longer change.");
    }

    private static void checkPickupAndDelivery() {
        InMemoryOrderRepository orders = new InMemoryOrderRepository();
        InMemoryCourierRepository couriers = new InMemoryCourierRepository();
        Order order = save(orders, OrderState.READY);
        couriers.add(courier("courier@example.com", CourierState.ASSIGNED, order.id()));
        couriers.add(courier("other@example.com", CourierState.IDLE, null));
        ConfirmPickup pickup = new ConfirmPickup(orders, couriers, new InMemoryDeliveryRepository());
        InMemoryBillingRepository billing = new InMemoryBillingRepository();
        ConfirmDelivery delivery = new ConfirmDelivery(orders, couriers, new InMemoryDeliveryRepository(),
                new FinalizeDeliveredOrder(orders, billing,
                        value -> FareCalculator.from(new PricingConfig(399, 200, 1500, 250)).price(value.lines())),
                new AutomaticDispatch(orders, couriers, new DispatchQueue(), new InMemoryRestaurantRepository(),
                        new CourierOffers()));

        checkReason(pickup.confirm("other@example.com", order.id()).reason(), "This order is not assigned to you.");
        checkReason(pickup.confirm("courier@example.com", 999).reason(), "This order is not assigned to you.");
        checkReason(delivery.confirm("courier@example.com", order.id()).reason(), "Confirm pickup before delivery.");
        check(pickup.confirm("courier@example.com", order.id()).confirmed(), "the assigned courier picks up");
        checkReason(pickup.confirm("courier@example.com", order.id()).reason(), "You already picked up this order.");
        checkReason(delivery.confirm("other@example.com", order.id()).reason(), "This order is not assigned to you.");
        check(delivery.confirm("courier@example.com", order.id()).reason() == null, "the carrying courier delivers");
        checkReason(delivery.confirm("courier@example.com", order.id()).reason(), "This order is not assigned to you.");
    }

    // The courier is assigned on purpose to an order that is still preparing, to show pickup checks the order too
    private static void checkPickupNeedsReadyOrder() {
        InMemoryOrderRepository orders = new InMemoryOrderRepository();
        InMemoryCourierRepository couriers = new InMemoryCourierRepository();
        Order order = save(orders, OrderState.PREPARING);
        couriers.add(courier("courier@example.com", CourierState.ASSIGNED, order.id()));
        ConfirmPickup.Result result = new ConfirmPickup(orders, couriers, new InMemoryDeliveryRepository()).confirm("courier@example.com", order.id());
        checkReason(result.reason(), "The order is not ready for pickup yet.");
        check(couriers.findByAccountEmail("courier@example.com").state() == CourierState.ASSIGNED,
                "a refused pickup leaves the courier assigned");
    }

    private static void checkRefused(OrderState from, OrderState to, String expected) {
        Order order = new Order(1, "alice@example.com", "Boustan", List.of(new OrderLine("Fries", 1, 499)), from);
        Order.Transition transition = order.transitionTo(to, to == OrderState.REJECTED ? "Closed early" : "");
        check(transition.order() == null && transition.errors().size() == 1, from + " -> " + to + " is refused");
        checkReason(transition.errors().get(0).message(), expected);
    }

    private static Order save(InMemoryOrderRepository orders, OrderState state) {
        Order order = new Order(orders.nextId(), "alice@example.com", "Boustan",
                List.of(new OrderLine("Fries", 1, 499)), state);
        orders.save(order);
        return order;
    }

    private static CourierProfile courier(String email, CourierState state, Long orderId) {
        return new CourierProfile(email, new Location(45.50, -73.57), state, orderId, List.of());
    }

    private static void checkReason(String actual, String expected) {
        check(expected.equals(actual), "expected \"" + expected + "\", got \"" + actual + "\"");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
