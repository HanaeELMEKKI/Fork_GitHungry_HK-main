package domain.order;

// Defines the legal transitions from PICKED_UP.
public final class PickedUpState extends AbstractOrderState {
    @Override
    protected OrderState state() { return OrderState.PICKED_UP; }

    @Override
    protected boolean allows(OrderState target) { return target == OrderState.DELIVERED; }
}
