package domain.order;

// Defines the legal transitions from CANCELLED.
public final class CancelledState extends AbstractOrderState {
    @Override
    protected OrderState state() { return OrderState.CANCELLED; }

    @Override
    protected boolean allows(OrderState target) { return false; }
}
