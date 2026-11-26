package domain.order;

// Defines the legal transitions from ACCEPTED.
public final class AcceptedState extends AbstractOrderState {
    @Override
    protected OrderState state() { return OrderState.ACCEPTED; }

    @Override
    protected boolean allows(OrderState target) { return target == OrderState.PREPARING; }
}
