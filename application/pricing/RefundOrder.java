package application.pricing;

import application.security.AuthorizationResult;
import application.security.PermissionService;
import application.security.ResourceTarget;
import domain.order.Order;
import domain.order.OrderState;
import domain.pricing.BillingRecord;
import domain.pricing.RefundLedgerEntry;
import domain.reg.Action;
import technicalservices.persistence.BillingRepository;
import technicalservices.persistence.Database;
import technicalservices.persistence.OrderRepository;

import java.time.Instant;

public final class RefundOrder {
    private final PermissionService permissions;
    private final OrderRepository orders;
    private final BillingRepository billing;

    public RefundOrder(PermissionService permissions, OrderRepository orders, BillingRepository billing) {
        this.permissions = permissions;
        this.orders = orders;
        this.billing = billing;
    }

    public static RefundOrder shared() {
        Database database = Database.getInstance();
        return new RefundOrder(PermissionService.shared(), database.orders(), database.billing());
    }

    public Result refund(String email, long orderId) {
        synchronized (orders) {
            AuthorizationResult authorization = permissions.authorize(email, Action.REFUND_ORDER,
                    ResourceTarget.order(orderId));
            if (!authorization.allowed()) return new Result(null, authorization, null);

            Order order = orders.findById(orderId);
            synchronized (billing) {
                RefundLedgerEntry existing = billing.findRefundByOrderId(orderId);
                if (order.state() == OrderState.REFUNDED && existing != null) {
                    return new Result(order, null, null);
                }

                Order.Transition transition = order.transitionTo(OrderState.REFUNDED);
                if (!transition.errors().isEmpty()) return refused(transition.errors().getFirst().message());
                BillingRecord charge = billing.findByOrderId(orderId);
                if (charge == null || charge.ledgerEntry().totalCents() == 0) {
                    return refused("This order has no refundable charge.");
                }

                // Persist the credit first so a failed ledger write leaves the order delivered.
                // The order snapshot cannot change while both repositories are locked.
                if (existing == null && !billing.saveRefundIfAbsent(new RefundLedgerEntry(
                        billing.nextLedgerEntryId(), orderId, charge.ledgerEntry().totalCents(), Instant.now()))) {
                    throw new IllegalStateException("Could not persist the refund entry.");
                }
                if (!orders.replace(order, transition.order())) {
                    throw new IllegalStateException("Could not persist the refunded order.");
                }
                return new Result(orders.findById(orderId), null, null);
            }
        }
    }

    private static Result refused(String reason) {
        return new Result(null, null, reason);
    }

    public record Result(Order order, AuthorizationResult refusal, String reason) {}
}
