package domain.reg;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

// An account is created with exactly one of these
public enum Role {
    CUSTOMER, RESTAURANT, COURIER, OPERATOR;

    // Trimmed and case-insensitive; empty when missing or not one of the four
    public static Optional<Role> parse(String value) {
        String key = AccountValidator.trim(value).toLowerCase(Locale.ROOT);
        for (Role role : values()) {
            if (role.name().toLowerCase(Locale.ROOT).equals(key)) {
                return Optional.of(role);
            }
        }
        return Optional.empty();
    }

    // Operator accounts are predefined, so nobody can register as one
    public boolean canSelfRegister() {
        return this != OPERATOR;
    }

    // Follows the user profiles in the project description (Appendix A) and R-DASH-01
    public boolean allows(Action action) {
        if (action == null) return false;
        return switch (this) {
            case CUSTOMER -> switch (action) {
                case BROWSE_MENU, PLACE_ORDER, VIEW_ORDER, VIEW_MY_ORDERS, CANCEL_ORDER, VIEW_HISTORY -> true;
                default -> false;
            };
            case RESTAURANT -> switch (action) {
                case VIEW_RESTAURANT_ORDERS, ACCEPT_ORDER, REJECT_ORDER, START_PREPARING, MARK_READY,
                        VIEW_RESTAURANT_MENU, MANAGE_MENU, PAUSE_RESTAURANT, VIEW_HISTORY -> true;
                default -> false;
            };
            case COURIER -> switch (action) {
                case GO_ON_DUTY, GO_OFF_DUTY, ACCEPT_OFFER, DECLINE_OFFER, CONFIRM_PICKUP, CONFIRM_DELIVERY,
                        VIEW_HISTORY -> true;
                default -> false;
            };
            // Operators are administrative only: they never place, prepare or deliver orders
            case OPERATOR -> switch (action) {
                case PAUSE_RESTAURANT, REOPEN_RESTAURANT, REASSIGN_ORDER, REFUND_ORDER, VIEW_ALL_ORDERS,
                        VIEW_LEDGER, RESET_SYSTEM, VIEW_HISTORY -> true;
                default -> false;
            };
        };
    }

    // The commands the dashboard may show for this role
    public List<Action> allowedActions() {
        List<Action> allowed = new ArrayList<>();
        for (Action action : Action.values()) {
            if (allows(action)) allowed.add(action);
        }
        return allowed;
    }
}
