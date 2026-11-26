package domain.reg;

// Protected operations. New actions must be explicitly allowed by Role.allows.
public enum Action {
    BROWSE_MENU,
    PLACE_ORDER,
    VIEW_ORDER,
    VIEW_MY_ORDERS,
    CANCEL_ORDER,
    VIEW_RESTAURANT_ORDERS,
    ACCEPT_ORDER,
    REJECT_ORDER,
    START_PREPARING,
    MARK_READY,
    VIEW_RESTAURANT_MENU,
    MANAGE_MENU,
    PAUSE_RESTAURANT,
    REOPEN_RESTAURANT,

    // Courier commands always act on the courier's own state and offer, so they never name an order
    GO_ON_DUTY,
    GO_OFF_DUTY,
    ACCEPT_OFFER,
    DECLINE_OFFER,
    CONFIRM_PICKUP,
    CONFIRM_DELIVERY,

    REASSIGN_ORDER,
    REFUND_ORDER,
    VIEW_ALL_ORDERS,
    VIEW_LEDGER,
    RESET_SYSTEM,

    // Every role has a history, but each one only sees its own part of it (R-PRC-04)
    VIEW_HISTORY
}
