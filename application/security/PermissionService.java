package application.security;

import domain.order.Order;
import domain.reg.Account;
import domain.reg.Action;
import domain.reg.Role;
import domain.restaurant.Restaurant;
import technicalservices.persistence.AccountRepository;
import technicalservices.persistence.Database;
import technicalservices.persistence.OrderRepository;
import technicalservices.persistence.RestaurantRepository;

import java.util.Locale;
import java.util.Objects;

import static application.security.AuthorizationResult.Status.*;

// Read-only authorization. Production callers supply the repositories from Database.getInstance().
// authenticatedEmail MUST come from a trusted backend session, never browser parameters.
// Task.25 must also use Account.email() as customerId when placing orders.
public final class PermissionService {

    private final AccountRepository accounts;
    private final RestaurantRepository restaurants;
    private final OrderRepository orders;

    public PermissionService(AccountRepository accounts, RestaurantRepository restaurants, OrderRepository orders) {
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.restaurants = Objects.requireNonNull(restaurants, "restaurants");
        this.orders = Objects.requireNonNull(orders, "orders");
    }

    // Checks against the shared database
    public static PermissionService shared() {
        Database db = Database.getInstance();
        return new PermissionService(db.accounts(), db.restaurants(), db.orders());
    }

    public AuthorizationResult authorize(String authenticatedEmail, Action action, ResourceTarget target) {
        if (authenticatedEmail == null || authenticatedEmail.isBlank()) {
            return new AuthorizationResult(UNAUTHENTICATED, "An authenticated account is required.");
        }
        Account account = accounts.findByEmail(authenticatedEmail.strip().toLowerCase(Locale.ROOT));
        if (account == null) {
            return new AuthorizationResult(UNAUTHENTICATED, "An authenticated account is required.");
        }
        if (action == null) {
            return new AuthorizationResult(INVALID_REQUEST, "Action is required.");
        }
        if (!account.role().allows(action)) {
            return new AuthorizationResult(FORBIDDEN, "This role cannot perform the requested action.");
        }

        return switch (action) {
            // These act on the caller's own data (or the whole system for the operator), so a target is a mistake
            case VIEW_MY_ORDERS, VIEW_HISTORY, GO_ON_DUTY, GO_OFF_DUTY, ACCEPT_OFFER, DECLINE_OFFER, CONFIRM_PICKUP,
                    CONFIRM_DELIVERY, VIEW_ALL_ORDERS, VIEW_LEDGER, RESET_SYSTEM -> authorizeWithoutTarget(target);
            case VIEW_ORDER, CANCEL_ORDER, ACCEPT_ORDER, REJECT_ORDER, START_PREPARING, MARK_READY,
                    REASSIGN_ORDER, REFUND_ORDER -> authorizeOrder(account, target);
            case BROWSE_MENU, PLACE_ORDER, VIEW_RESTAURANT_ORDERS, VIEW_RESTAURANT_MENU, MANAGE_MENU,
                    PAUSE_RESTAURANT, REOPEN_RESTAURANT -> authorizeRestaurant(account, action, target);
        };
    }

    private static AuthorizationResult authorizeWithoutTarget(ResourceTarget target) {
        return target == null || (target.restaurantName() == null && target.orderId() == null)
                ? allowed() : new AuthorizationResult(INVALID_REQUEST, "This action needs no resource target.");
    }

    private AuthorizationResult authorizeOrder(Account account, ResourceTarget target) {
        if (target == null || target.orderId() == null || target.orderId() <= 0 || target.restaurantName() != null) {
            return new AuthorizationResult(INVALID_REQUEST, "A positive order ID and no restaurant target are required.");
        }
        Order order = orders.findById(target.orderId());
        if (order == null) return inaccessibleOrder();
        // The operator oversees every order, so it only has to exist
        if (account.role() == Role.OPERATOR) return allowed();
        if (account.role() == Role.CUSTOMER) {
            return account.email().equals(order.customerId()) ? allowed() : inaccessibleOrder();
        }
        return order.restaurantName() != null
                && order.restaurantName().equals(account.restaurantName())
                && restaurants.findByName(order.restaurantName()) != null
                ? allowed() : inaccessibleOrder();
    }

    private AuthorizationResult authorizeRestaurant(Account account, Action action, ResourceTarget target) {
        if (target == null || target.restaurantName() == null || target.restaurantName().isBlank()
                || target.orderId() != null) {
            return new AuthorizationResult(INVALID_REQUEST, "A restaurant name and no order target are required.");
        }
        Restaurant restaurant = restaurants.findByName(target.restaurantName());
        if (restaurant == null || (account.role() == Role.RESTAURANT
                && !restaurant.name().equals(account.restaurantName()))) {
            return new AuthorizationResult(NOT_FOUND_OR_INACCESSIBLE, "Restaurant was not found or is inaccessible.");
        }
        if (action == Action.BROWSE_MENU && !restaurant.isOpen()) {
            return new AuthorizationResult(NOT_FOUND_OR_INACCESSIBLE, "Menu is not accessible for browsing.");
        }
        // Placement, cancellation and transition validity remain in the existing ORD services.
        return allowed();
    }

    private static AuthorizationResult inaccessibleOrder() {
        return new AuthorizationResult(NOT_FOUND_OR_INACCESSIBLE, "Order was not found or is inaccessible.");
    }

    private static AuthorizationResult allowed() {
        return new AuthorizationResult(ALLOWED, "Allowed.");
    }
}
