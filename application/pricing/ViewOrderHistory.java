package application.pricing;

import application.security.AuthorizationResult;
import application.security.PermissionService;
import domain.common.StateTransition;
import domain.delivery.CompletedDelivery;
import domain.delivery.CourierProfile;
import domain.order.Order;
import domain.order.OrderState;
import domain.pricing.BillingRecord;
import domain.pricing.LedgerEntry;
import domain.pricing.OrderSummary;
import domain.pricing.RefundLedgerEntry;
import domain.reg.Account;
import domain.reg.Action;
import domain.reg.Role;
import domain.restaurant.Restaurant;
import technicalservices.persistence.AccountRepository;
import technicalservices.persistence.BillingRepository;
import technicalservices.persistence.CourierRepository;
import technicalservices.persistence.Database;
import technicalservices.persistence.DeliveryRepository;
import technicalservices.persistence.OrderRepository;
import technicalservices.persistence.RestaurantRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

// Order history scoped by role (R-PRC-04): a customer sees their own orders, a restaurant the orders
// placed with it, a courier the orders they delivered, and the operator every order and the ledger.
// History never shows more than the permissions allow elsewhere, so couriers never see what an order cost.
// Each entry puts together the order (ORD), its courier (DLV) and what it was charged (PRC).
public final class ViewOrderHistory {

    // updatedAt is the time of the order's last state change; totalCents is null until it is billed;
    // courierName is the courier carrying or who delivered the order, null before one is assigned
    public record Entry(long orderId, String restaurantName, OrderState state, Instant updatedAt, Long totalCents,
                        String courierName) {}

    // refusal is null when the history can be shown
    public record Result(AuthorizationResult refusal, List<Entry> orders, List<LedgerEntry> ledger,
                         List<RefundLedgerEntry> refunds) {}

    // refusal is null when the summary can be shown
    public record SummaryResult(AuthorizationResult refusal, OrderSummary summary) {}

    private final PermissionService permissions;
    private final AccountRepository accounts;
    private final RestaurantRepository restaurants;
    private final OrderRepository orders;
    private final BillingRepository billing;
    private final DeliveryRepository deliveries;
    private final CourierRepository couriers;

    public ViewOrderHistory(PermissionService permissions, AccountRepository accounts, RestaurantRepository restaurants,
                            OrderRepository orders, BillingRepository billing, DeliveryRepository deliveries,
                            CourierRepository couriers) {
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.restaurants = Objects.requireNonNull(restaurants, "restaurants");
        this.orders = Objects.requireNonNull(orders, "orders");
        this.billing = Objects.requireNonNull(billing, "billing");
        this.deliveries = Objects.requireNonNull(deliveries, "deliveries");
        this.couriers = Objects.requireNonNull(couriers, "couriers");
    }

    public static ViewOrderHistory shared() {
        Database db = Database.getInstance();
        return new ViewOrderHistory(PermissionService.shared(), db.accounts(), db.restaurants(), db.orders(),
                db.billing(), db.deliveries(), db.couriers());
    }

    public Result view(String email) {
        synchronized (orders) {
            return snapshot(email);
        }
    }

    private Result snapshot(String email) {
        AuthorizationResult result = permissions.authorize(email, Action.VIEW_HISTORY, null);
        if (!result.allowed()) {
            return new Result(result, List.of(), List.of(), List.of());
        }
        Account account = accounts.findByEmail(email.strip().toLowerCase(Locale.ROOT));
        Set<Long> delivered = deliveredBy(account.email());
        boolean showCharges = account.role() != Role.COURIER;
        Map<Long, String> courierByOrder = courierByOrder();
        List<Entry> entries = new ArrayList<>();
        for (Order order : allOrders()) {
            if (canSee(account, order, delivered)) {
                entries.add(entry(order, showCharges, courierByOrder.get(order.id())));
            }
        }
        boolean showLedger = permissions.authorize(email, Action.VIEW_LEDGER, null).allowed();
        return new Result(null, entries, showLedger ? ledger() : List.of(),
                showLedger ? billing.findAllRefunds() : List.of());
    }

    // The summary of one delivered order. An order outside the caller's history gets the same answer
    // as a missing one, so changing the id in a request does not reveal other users' orders.
    public SummaryResult summary(String email, long orderId) {
        AuthorizationResult result = permissions.authorize(email, Action.VIEW_HISTORY, null);
        if (!result.allowed()) {
            return new SummaryResult(result, null);
        }
        Account account = accounts.findByEmail(email.strip().toLowerCase(Locale.ROOT));
        if (account.role() == Role.COURIER) {
            return refused(AuthorizationResult.Status.FORBIDDEN, "Couriers cannot see what an order cost.");
        }
        Order order = orders.findById(orderId);
        if (order == null || !canSee(account, order, Set.of())) {
            return refused(AuthorizationResult.Status.NOT_FOUND_OR_INACCESSIBLE, "Order was not found or is inaccessible.");
        }
        BillingRecord record = billing.findByOrderId(orderId);
        if (record == null) {
            return refused(AuthorizationResult.Status.NOT_FOUND_OR_INACCESSIBLE,
                    "The summary is ready once the order is delivered.");
        }
        return new SummaryResult(null, record.summary());
    }

    private static SummaryResult refused(AuthorizationResult.Status status, String reason) {
        return new SummaryResult(new AuthorizationResult(status, reason), null);
    }

    private static boolean canSee(Account account, Order order, Set<Long> delivered) {
        return switch (account.role()) {
            case CUSTOMER -> order.customerId().equals(account.email());
            case RESTAURANT -> order.restaurantName().equals(account.restaurantName());
            case COURIER -> delivered.contains(order.id());
            case OPERATOR -> true;
        };
    }

    private Set<Long> deliveredBy(String courierId) {
        Set<Long> ids = new HashSet<>();
        for (CompletedDelivery delivery : deliveries.findCompletedDeliveries()) {
            if (delivery.courierId().equals(courierId)) ids.add(delivery.orderId());
        }
        return ids;
    }

    private List<Order> allOrders() {
        List<Order> all = new ArrayList<>();
        for (Restaurant restaurant : restaurants.findAll()) {
            all.addAll(orders.findByRestaurant(restaurant.name()));
        }
        all.sort(Comparator.comparingLong(Order::id));
        return all;
    }

    // The email of the courier carrying each order now, or of the one who delivered it
    private Map<Long, String> courierByOrder() {
        Map<Long, String> byOrder = new HashMap<>();
        for (CompletedDelivery delivery : deliveries.findCompletedDeliveries()) {
            byOrder.put(delivery.orderId(), delivery.courierId());
        }
        for (CourierProfile courier : couriers.findAll()) {
            if (courier.assignedOrderId() != null) byOrder.put(courier.assignedOrderId(), courier.accountEmail());
        }
        return byOrder;
    }

    // Other users see a courier by first name only, not their email
    private String courierName(String courierEmail) {
        if (courierEmail == null) return null;
        Account courier = accounts.findByEmail(courierEmail);
        return courier == null ? null : courier.firstName();
    }

    private Entry entry(Order order, boolean showCharges, String courierEmail) {
        List<StateTransition> history = order.history();
        Instant updatedAt = history.isEmpty() ? null : history.get(history.size() - 1).occurredAt();
        BillingRecord record = showCharges ? billing.findByOrderId(order.id()) : null;
        Long total = record == null ? null : record.ledgerEntry().totalCents();
        return new Entry(order.id(), order.restaurantName(), order.state(), updatedAt, total,
                courierName(courierEmail));
    }

    // The ledger in the order it was written
    private List<LedgerEntry> ledger() {
        List<LedgerEntry> entries = new ArrayList<>();
        for (BillingRecord record : billing.findAll()) entries.add(record.ledgerEntry());
        entries.sort(Comparator.comparingLong(LedgerEntry::entryId));
        return entries;
    }
}
