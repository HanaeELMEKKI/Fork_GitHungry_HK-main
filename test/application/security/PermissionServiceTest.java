package application.security;

import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.reg.Account;
import domain.reg.Action;
import domain.reg.PasswordHash;
import domain.reg.Role;
import domain.restaurant.MenuItem;
import domain.restaurant.MenuItemStatus;
import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;
import technicalservices.persistence.InMemoryAccountRepository;
import technicalservices.persistence.InMemoryOrderRepository;
import technicalservices.persistence.InMemoryRestaurantRepository;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static domain.reg.Action.*;
import static application.security.AuthorizationResult.Status.*;

// Uses isolated repositories only. Run from the repository root: python test/run_tests.py
public final class PermissionServiceTest {

    private final InMemoryAccountRepository accounts = new InMemoryAccountRepository();
    private final InMemoryRestaurantRepository restaurants = new InMemoryRestaurantRepository();
    private final InMemoryOrderRepository orders = new InMemoryOrderRepository();
    private final PermissionService permissions = new PermissionService(accounts, restaurants, orders);

    private PermissionServiceTest() {
        PasswordHash password = PasswordHash.of("fictional-test-password");
        addAccount("alice@example.com", Role.CUSTOMER, "", password);
        addAccount("bob@example.com", Role.CUSTOMER, "", password);
        addAccount("north@example.com", Role.RESTAURANT, "North Cafe", password);
        addAccount("south@example.com", Role.RESTAURANT, "South Cafe", password);
        addAccount("courier@example.com", Role.COURIER, "", password);
        addAccount("operator@example.com", Role.OPERATOR, "", password);
        addAccount("unassigned@example.com", Role.RESTAURANT, "", password);
        addAccount("missing-cafe@example.com", Role.RESTAURANT, "Missing Cafe", password);
        List<MenuItem> menu = List.of(new MenuItem("fries", "Fries", 499, MenuItemStatus.AVAILABLE));
        restaurants.add(new Restaurant("North Cafe", RestaurantStatus.OPEN, menu));
        restaurants.add(new Restaurant("South Cafe", RestaurantStatus.PAUSED, menu));
        restaurants.add(new Restaurant("Closed Cafe", RestaurantStatus.CLOSED, menu));
        addOrder(1, "alice@example.com", "North Cafe", OrderState.PLACED);
        addOrder(2, "bob@example.com", "North Cafe", OrderState.PLACED);
        addOrder(3, "alice@example.com", "South Cafe", OrderState.READY);
        addOrder(4, "alice@example.com", "North Cafe", OrderState.ACCEPTED);
    }

    public static void main(String[] args) {
        PermissionServiceTest test = new PermissionServiceTest();
        List<Account> accountsBefore = test.accounts.findAll();
        List<Restaurant> restaurantsBefore = test.restaurants.findAll();
        List<Order> northBefore = test.orders.findByRestaurant("North Cafe");
        List<Order> southBefore = test.orders.findByRestaurant("South Cafe");
        test.checkRoleMatrix();
        test.checkCustomerOwnership();
        test.checkRestaurantOwnership();
        test.checkOrderWithoutRestaurant();
        test.checkOperators();
        test.checkCouriers();
        test.checkInvalidRequests();
        test.checkBusinessValidationStaysSeparate();
        check(test.accounts.findAll().equals(accountsBefore), "authorization does not change accounts");
        check(test.restaurants.findAll().equals(restaurantsBefore), "authorization does not change restaurants or menus");
        check(test.orders.findByRestaurant("North Cafe").equals(northBefore)
                && test.orders.findByRestaurant("South Cafe").equals(southBefore), "authorization does not change orders");
        check(test.orders.nextId() == 5, "authorization does not create orders or consume IDs");
        System.out.println("PermissionServiceTest passed");
    }

    private void checkRoleMatrix() {
        checkRole("alice@example.com", EnumSet.of(BROWSE_MENU, PLACE_ORDER, VIEW_ORDER, VIEW_MY_ORDERS, CANCEL_ORDER,
                VIEW_HISTORY));
        checkRole("north@example.com", EnumSet.of(VIEW_RESTAURANT_ORDERS, ACCEPT_ORDER, REJECT_ORDER,
                START_PREPARING, MARK_READY, VIEW_RESTAURANT_MENU, MANAGE_MENU, PAUSE_RESTAURANT, VIEW_HISTORY));
        checkRole("operator@example.com", EnumSet.of(PAUSE_RESTAURANT, REOPEN_RESTAURANT, REASSIGN_ORDER,
                REFUND_ORDER, VIEW_ALL_ORDERS, VIEW_LEDGER, RESET_SYSTEM, VIEW_HISTORY));
        checkRole("courier@example.com", EnumSet.of(GO_ON_DUTY, GO_OFF_DUTY, ACCEPT_OFFER, DECLINE_OFFER,
                CONFIRM_PICKUP, CONFIRM_DELIVERY, VIEW_HISTORY));
        // There is no role/owner override in the API: each request uses the stored account's role.
        allow("operator@example.com", REOPEN_RESTAURANT, ResourceTarget.restaurant("North Cafe"));
        deny("north@example.com", REOPEN_RESTAURANT, ResourceTarget.restaurant("North Cafe"), FORBIDDEN);
    }

    private void checkRole(String email, Set<Action> allowedActions) {
        for (Action action : Action.values()) {
            AuthorizationResult result = permissions.authorize(email, action, targetFor(action));
            check(result.allowed() == allowedActions.contains(action), "role matrix: " + email + " / " + action);
            check(result.status() == (allowedActions.contains(action) ? ALLOWED : FORBIDDEN),
                    "existing courier and other forbidden roles are distinguished from unknown accounts");
            check(result.reason() != null && !result.reason().isBlank(), "decisions have a clear reason");
        }
        Role role = accounts.findByEmail(email).role();
        check(role.allowedActions().equals(List.copyOf(allowedActions)), "allowed action list matches: " + email);
    }

    private static ResourceTarget targetFor(Action action) {
        return switch (action) {
            case VIEW_MY_ORDERS, VIEW_HISTORY, GO_ON_DUTY, GO_OFF_DUTY, ACCEPT_OFFER, DECLINE_OFFER, CONFIRM_PICKUP,
                    CONFIRM_DELIVERY, VIEW_ALL_ORDERS, VIEW_LEDGER, RESET_SYSTEM -> null;
            case VIEW_ORDER, CANCEL_ORDER, ACCEPT_ORDER, REJECT_ORDER, START_PREPARING, MARK_READY,
                    REASSIGN_ORDER, REFUND_ORDER -> ResourceTarget.order(1);
            default -> ResourceTarget.restaurant("North Cafe");
        };
    }

    private void checkCustomerOwnership() {
        for (Action action : List.of(VIEW_ORDER, CANCEL_ORDER)) {
            allow("alice@example.com", action, ResourceTarget.order(1));
            allow("bob@example.com", action, ResourceTarget.order(2));
            AuthorizationResult other = permissions.authorize("alice@example.com", action, ResourceTarget.order(2));
            AuthorizationResult missing = permissions.authorize("alice@example.com", action, ResourceTarget.order(999));
            check(other.equals(missing) && other.status() == NOT_FOUND_OR_INACCESSIBLE,
                    "other customer's order and nonexistent order have identical safe errors");
            check(!other.reason().contains("bob") && !other.reason().contains("North Cafe")
                    && !other.reason().contains("Fries"), "order errors reveal no owner, restaurant or items");
        }
        allow(" ALICE@EXAMPLE.COM ", VIEW_ORDER, ResourceTarget.order(1));
        allow("alice@example.com", VIEW_MY_ORDERS, null);
        allow("alice@example.com", VIEW_MY_ORDERS, new ResourceTarget(null, null));
        deny("alice@example.com", VIEW_MY_ORDERS, ResourceTarget.order(2), INVALID_REQUEST);
    }

    private void checkRestaurantOwnership() {
        for (Action action : List.of(ACCEPT_ORDER, REJECT_ORDER, START_PREPARING, MARK_READY)) {
            allow("north@example.com", action, ResourceTarget.order(1));
            allow("south@example.com", action, ResourceTarget.order(3));
            AuthorizationResult other = permissions.authorize("north@example.com", action, ResourceTarget.order(3));
            AuthorizationResult missing = permissions.authorize("north@example.com", action, ResourceTarget.order(999));
            check(other.equals(missing) && other.status() == NOT_FOUND_OR_INACCESSIBLE,
                    "staff cannot access another restaurant's order or discover its contents");
            deny("south@example.com", action, ResourceTarget.order(1), NOT_FOUND_OR_INACCESSIBLE);
            deny("unassigned@example.com", action, ResourceTarget.order(1), NOT_FOUND_OR_INACCESSIBLE);
            deny("missing-cafe@example.com", action, ResourceTarget.order(1), NOT_FOUND_OR_INACCESSIBLE);
            deny("north@example.com", action, new ResourceTarget("North Cafe", 3L), INVALID_REQUEST);
        }
        for (Action action : List.of(VIEW_RESTAURANT_ORDERS, VIEW_RESTAURANT_MENU, MANAGE_MENU, PAUSE_RESTAURANT)) {
            allow("north@example.com", action, ResourceTarget.restaurant("North Cafe"));
            allow("south@example.com", action, ResourceTarget.restaurant("South Cafe"));
            deny("north@example.com", action, ResourceTarget.restaurant("South Cafe"), NOT_FOUND_OR_INACCESSIBLE);
            deny("south@example.com", action, ResourceTarget.restaurant("North Cafe"), NOT_FOUND_OR_INACCESSIBLE);
            deny("unassigned@example.com", action, ResourceTarget.restaurant("North Cafe"), NOT_FOUND_OR_INACCESSIBLE);
            deny("missing-cafe@example.com", action, ResourceTarget.restaurant("Missing Cafe"), NOT_FOUND_OR_INACCESSIBLE);
        }
    }

    private void checkOrderWithoutRestaurant() {
        InMemoryOrderRepository isolatedOrders = new InMemoryOrderRepository();
        Order order = new Order(1, "alice@example.com", null,
                List.of(new OrderLine("Fries", 1, 499)), OrderState.PLACED);
        isolatedOrders.save(order);
        PermissionService service = new PermissionService(accounts, restaurants, isolatedOrders);
        for (Action action : List.of(ACCEPT_ORDER, REJECT_ORDER, START_PREPARING, MARK_READY)) {
            AuthorizationResult result = service.authorize("north@example.com", action, ResourceTarget.order(1));
            check(!result.allowed() && result.status() == NOT_FOUND_OR_INACCESSIBLE,
                    "order with null restaurant is denied without throwing: " + action);
        }
        check(isolatedOrders.findById(1) == order, "null-restaurant order is unchanged");
    }

    private void checkOperators() {
        for (String name : List.of("North Cafe", "South Cafe", "Closed Cafe")) {
            allow("operator@example.com", PAUSE_RESTAURANT, ResourceTarget.restaurant(name));
            allow("operator@example.com", REOPEN_RESTAURANT, ResourceTarget.restaurant(name));
        }
        deny("operator@example.com", REOPEN_RESTAURANT, ResourceTarget.restaurant("Missing Cafe"), NOT_FOUND_OR_INACCESSIBLE);
        // The operator can refund or reassign any order, but never place, prepare or deliver one
        for (long id = 1; id <= 4; id++) {
            allow("operator@example.com", REFUND_ORDER, ResourceTarget.order(id));
            allow("operator@example.com", REASSIGN_ORDER, ResourceTarget.order(id));
        }
        deny("operator@example.com", REFUND_ORDER, ResourceTarget.order(999), NOT_FOUND_OR_INACCESSIBLE);
        deny("operator@example.com", REFUND_ORDER, ResourceTarget.restaurant("North Cafe"), INVALID_REQUEST);
        for (Action action : List.of(VIEW_ALL_ORDERS, VIEW_LEDGER, RESET_SYSTEM, VIEW_HISTORY)) {
            allow("operator@example.com", action, null);
            deny("operator@example.com", action, ResourceTarget.order(1), INVALID_REQUEST);
        }
        for (Action action : List.of(PLACE_ORDER, ACCEPT_ORDER, START_PREPARING, MARK_READY, CONFIRM_PICKUP,
                CONFIRM_DELIVERY)) {
            deny("operator@example.com", action, targetFor(action), FORBIDDEN);
        }
        for (String email : List.of("alice@example.com", "north@example.com", "courier@example.com")) {
            deny(email, REFUND_ORDER, ResourceTarget.order(1), FORBIDDEN);
            deny(email, RESET_SYSTEM, null, FORBIDDEN);
            deny(email, VIEW_LEDGER, null, FORBIDDEN);
        }
    }

    private void checkCouriers() {
        // A courier cannot choose an order, so its commands never name one
        for (Action action : List.of(GO_ON_DUTY, GO_OFF_DUTY, ACCEPT_OFFER, DECLINE_OFFER, CONFIRM_PICKUP,
                CONFIRM_DELIVERY, VIEW_HISTORY)) {
            allow("courier@example.com", action, null);
            deny("courier@example.com", action, ResourceTarget.order(1), INVALID_REQUEST);
            deny("courier@example.com", action, ResourceTarget.restaurant("North Cafe"), INVALID_REQUEST);
        }
        for (Action action : List.of(PLACE_ORDER, ACCEPT_ORDER, MARK_READY, VIEW_ORDER, REASSIGN_ORDER)) {
            deny("courier@example.com", action, targetFor(action), FORBIDDEN);
        }
        for (String email : List.of("alice@example.com", "north@example.com")) {
            deny(email, CONFIRM_PICKUP, null, FORBIDDEN);
            deny(email, GO_ON_DUTY, null, FORBIDDEN);
            allow(email, VIEW_HISTORY, null);
        }
    }

    private void checkInvalidRequests() {
        for (String email : new String[] { null, "", " \t", "unknown@example.com" }) {
            deny(email, PLACE_ORDER, ResourceTarget.restaurant("North Cafe"), UNAUTHENTICATED);
        }
        deny("alice@example.com", null, null, INVALID_REQUEST);
        for (ResourceTarget target : new ResourceTarget[] { null, new ResourceTarget(null, null),
                ResourceTarget.order(0), ResourceTarget.order(-1), ResourceTarget.restaurant("North Cafe"),
                new ResourceTarget("North Cafe", 1L) }) {
            deny("alice@example.com", VIEW_ORDER, target, INVALID_REQUEST);
            deny("north@example.com", ACCEPT_ORDER, target, INVALID_REQUEST);
        }
        for (ResourceTarget target : new ResourceTarget[] { null, new ResourceTarget(null, null),
                ResourceTarget.restaurant(""), ResourceTarget.restaurant(" \t"), ResourceTarget.order(1),
                new ResourceTarget("North Cafe", 1L) }) {
            deny("alice@example.com", PLACE_ORDER, target, INVALID_REQUEST);
            deny("operator@example.com", PAUSE_RESTAURANT, target, INVALID_REQUEST);
        }
        deny("alice@example.com", PLACE_ORDER, ResourceTarget.restaurant("Missing Cafe"), NOT_FOUND_OR_INACCESSIBLE);
        deny("alice@example.com", VIEW_ORDER, ResourceTarget.order(999), NOT_FOUND_OR_INACCESSIBLE);
        deny("north@example.com", ACCEPT_ORDER, ResourceTarget.order(999), NOT_FOUND_OR_INACCESSIBLE);
    }

    private void checkBusinessValidationStaysSeparate() {
        allow("alice@example.com", BROWSE_MENU, ResourceTarget.restaurant("North Cafe"));
        for (String name : List.of("South Cafe", "Closed Cafe")) {
            deny("alice@example.com", BROWSE_MENU, ResourceTarget.restaurant(name), NOT_FOUND_OR_INACCESSIBLE);
            allow("alice@example.com", PLACE_ORDER, ResourceTarget.restaurant(name));
        }
        allow("alice@example.com", CANCEL_ORDER, ResourceTarget.order(3)); // READY: ORD must reject actual cancellation.
        allow("alice@example.com", CANCEL_ORDER, ResourceTarget.order(4)); // ACCEPTED: same ownership rule.
        allow("north@example.com", MARK_READY, ResourceTarget.order(1)); // PLACED: state validation belongs to ORD.
        allow("south@example.com", START_PREPARING, ResourceTarget.order(3));
    }

    private void allow(String email, Action action, ResourceTarget target) {
        AuthorizationResult result = permissions.authorize(email, action, target);
        check(result.allowed() && result.status() == ALLOWED, "allowed: " + email + " / " + action);
    }

    private void deny(String email, Action action, ResourceTarget target, AuthorizationResult.Status status) {
        AuthorizationResult result = permissions.authorize(email, action, target);
        check(!result.allowed() && result.status() == status, "denied with " + status + ": " + email + " / " + action);
    }

    private void addAccount(String email, Role role, String restaurantName, PasswordHash password) {
        check(accounts.add(new Account(email, role, "Demo", "User", restaurantName, password)), "fixture account added");
    }

    private void addOrder(long id, String customer, String restaurant, OrderState state) {
        orders.save(new Order(id, customer, restaurant, List.of(new OrderLine("Fries", 1, 499)), state));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
