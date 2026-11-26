package domain.order;

// A delivered order can only move to refunded.
public final class DeliveredState extends AbstractOrderState {
    @Override
    protected OrderState state() { return OrderState.DELIVERED; }

    @Override
    protected boolean allows(OrderState target) { return target == OrderState.REFUNDED; }
}
