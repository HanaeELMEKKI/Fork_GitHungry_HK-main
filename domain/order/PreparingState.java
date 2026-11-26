package domain.order;

// Defines the legal transitions from PREPARING.
public final class PreparingState extends AbstractOrderState {
    @Override
    protected OrderState state() { return OrderState.PREPARING; }

    @Override
    protected boolean allows(OrderState target) { return target == OrderState.READY; }
}
