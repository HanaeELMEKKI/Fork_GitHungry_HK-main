package domain.order;

// Defines the legal transitions from REFUNDED.
public final class RefundedState extends AbstractOrderState {
    @Override
    protected OrderState state() { return OrderState.REFUNDED; }

    @Override
    protected boolean allows(OrderState target) { return false; }
}
