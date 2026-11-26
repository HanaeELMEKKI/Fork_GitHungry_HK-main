package domain.order;

// Defines the legal transitions from READY.
public final class ReadyState extends AbstractOrderState {
    @Override
    protected OrderState state() { return OrderState.READY; }

    @Override
    protected boolean allows(OrderState target) { return target == OrderState.PICKED_UP; }
}
