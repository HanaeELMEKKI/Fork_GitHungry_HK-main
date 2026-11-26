package application.delivery;

import application.pricing.FinalizeDeliveredOrder;
import domain.delivery.CompletedDelivery;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.delivery.HandoffRecord;
import domain.order.Order;
import domain.order.OrderState;
import technicalservices.persistence.CourierRepository;
import technicalservices.persistence.Database;
import technicalservices.persistence.DeliveryRepository;
import technicalservices.persistence.OrderRepository;

import java.time.Instant;
import java.util.Objects;

// DLV application operation. It validates and persists delivery first, then invokes PRC's application API.
public final class ConfirmDelivery {
    private final OrderRepository orders;
    private final CourierRepository couriers;
    private final DeliveryRepository deliveries;
    private final FinalizeDeliveredOrder billing;
    private final AutomaticDispatch dispatcher;

    public ConfirmDelivery(OrderRepository orders, CourierRepository couriers, DeliveryRepository deliveries,
                           FinalizeDeliveredOrder billing, AutomaticDispatch dispatcher) {
        this.orders = Objects.requireNonNull(orders);
        this.couriers = Objects.requireNonNull(couriers);
        this.deliveries = Objects.requireNonNull(deliveries);
        this.billing = Objects.requireNonNull(billing);
        this.dispatcher = Objects.requireNonNull(dispatcher);
    }

    public static ConfirmDelivery shared() {
        Database database = Database.getInstance();
        return new ConfirmDelivery(database.orders(), database.couriers(), database.deliveries(),
                FinalizeDeliveredOrder.shared(), AutomaticDispatch.shared());
    }

    public Result confirm(String courierEmail, long orderId) {
        synchronized (orders) {
            synchronized (couriers) {
                CourierProfile courier = couriers.findByAccountEmail(courierEmail);
                Order order = orders.findById(orderId);
                // A missing order and someone else's order get the same answer
                if (courier == null || order == null || !Long.valueOf(orderId).equals(courier.assignedOrderId())) {
                    return Result.refused("This order is not assigned to you.");
                }
                if (courier.state() != CourierState.CARRYING) return Result.refused("Confirm pickup before delivery.");
                CourierProfile.Transition courierTransition = courier.confirmDelivery(orderId);
                Order.Transition orderTransition = order.transitionTo(OrderState.DELIVERED);
                if (!orderTransition.errors().isEmpty()) return Result.refused(orderTransition.errors().get(0).message());
                if (!courierTransition.errors().isEmpty()) return Result.refused(courierTransition.errors().get(0).message());
                if (!orders.replace(order, orderTransition.order()) || !couriers.replace(courier, courierTransition.courier())) {
                    throw new IllegalStateException("Could not persist delivery confirmation.");
                }
                // Kept for the courier's history, since the courier no longer holds the order after this
                deliveries.saveCompletedDelivery(new CompletedDelivery(orderId, courier.courierId()));
                deliveries.saveHandoff(new HandoffRecord(orderId, courier.courierId(), HandoffRecord.Type.DELIVERY, Instant.now()));
            }
        }
        dispatcher.retryQueue();
        // This is the DLV-to-PRC application-layer handoff. Billing errors remain visible to the caller;
        // the delivered state allows FinalizeDeliveredOrder to be safely retried.
        return Result.success(billing.finalizeOrder(orderId).created());
    }

    // reason is null when the delivery was confirmed
    public record Result(boolean confirmed, boolean billingCreated, String reason) {
        static Result success(boolean billingCreated) { return new Result(true, billingCreated, null); }
        static Result refused(String reason) { return new Result(false, false, reason); }
    }
}
