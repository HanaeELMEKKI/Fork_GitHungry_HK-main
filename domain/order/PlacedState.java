package domain.order;

// Defines the legal transitions from PLACED.
public final class PlacedState extends AbstractOrderState {
    @Override
    protected OrderState state() { return OrderState.PLACED; }

    @Override
    protected boolean allows(OrderState target) { return target == OrderState.ACCEPTED || target == OrderState.REJECTED || target == OrderState.CANCELLED; }
}
