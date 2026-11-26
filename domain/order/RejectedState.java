package domain.order;

// Defines the legal transitions from REJECTED.
public final class RejectedState extends AbstractOrderState {
    @Override
    protected OrderState state() { return OrderState.REJECTED; }

    @Override
    protected boolean allows(OrderState target) { return false; }
}
