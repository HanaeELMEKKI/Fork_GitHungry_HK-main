package application.pricing;

import application.security.AuthorizationResult;
import application.security.PermissionService;
import domain.common.Location;
import domain.common.StateTransition;
import domain.delivery.CompletedDelivery;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.pricing.BillingRecord;
import domain.pricing.Fare;
import domain.pricing.FareCalculator;
import domain.pricing.LedgerEntry;
import domain.pricing.OrderSummary;
import domain.pricing.PricingConfig;
import domain.reg.Account;
import domain.reg.PasswordHash;
import domain.reg.Role;
import domain.restaurant.MenuItem;
import domain.restaurant.MenuItemStatus;
import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;
import technicalservices.persistence.InMemoryAccountRepository;
import technicalservices.persistence.InMemoryBillingRepository;
import technicalservices.persistence.InMemoryCourierRepository;
import technicalservices.persistence.InMemoryDeliveryRepository;
import technicalservices.persistence.InMemoryOrderRepository;
import technicalservices.persistence.InMemoryRestaurantRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

// Two customers, two restaurants and two couriers share four orders, so each role's history can be
// checked against exactly the orders it should see, and no one can open a summary outside it. Run from the repository root: python3 test/run_tests.py
public final class ViewOrderHistoryTest {

    private static final FareCalculator FARES = FareCalculator.from(new PricingConfig(399, 200, 1500, 250));

    private final InMemoryAccountRepository accounts = new InMemoryAccountRepository();
    private final InMemoryRestaurantRepository restaurants = new InMemoryRestaurantRepository();
    private final InMemoryOrderRepository orders = new InMemoryOrderRepository();
    private final InMemoryBillingRepository billing = new InMemoryBillingRepository();
    private final InMemoryDeliveryRepository deliveries = new InMemoryDeliveryRepository();
    private final InMemoryCourierRepository couriers = new InMemoryCourierRepository();
    private final ViewOrderHistory history = new ViewOrderHistory(new PermissionService(accounts, restaurants, orders),
            accounts, restaurants, orders, billing, deliveries, couriers);

    private ViewOrderHistoryTest() {
        PasswordHash password = PasswordHash.of("fictional-test-password");
        accounts.add(new Account("alice@example.com", Role.CUSTOMER, "Alice", "Test", "", password));
        accounts.add(new Account("bob@example.com", Role.CUSTOMER, "Bob", "Test", "", password));
        accounts.add(new Account("north@example.com", Role.RESTAURANT, "North", "Test", "North Cafe", password));
        accounts.add(new Account("south@example.com", Role.RESTAURANT, "South", "Test", "South Cafe", password));
        accounts.add(new Account("courier@example.com", Role.COURIER, "Robin", "Test", "", password));
        accounts.add(new Account("courier.two@example.com", Role.COURIER, "Casey", "Test", "", password));
        accounts.add(new Account("operator@example.com", Role.OPERATOR, "Taylor", "Test", "", password));
        List<MenuItem> menu = List.of(new MenuItem("fries", "Fries", 499, MenuItemStatus.AVAILABLE));
        restaurants.add(new Restaurant("North Cafe", RestaurantStatus.OPEN, menu));
        restaurants.add(new Restaurant("South Cafe", RestaurantStatus.OPEN, menu));

        addOrder(1, "alice@example.com", "North Cafe", OrderState.DELIVERED);
        addOrder(2, "bob@example.com", "North Cafe", OrderState.PLACED);
        addOrder(3, "alice@example.com", "South Cafe", OrderState.READY);
        addOrder(4, "bob@example.com", "South Cafe", OrderState.DELIVERED);
        bill(1);
        bill(4);
        deliveries.saveCompletedDelivery(new CompletedDelivery(1, "courier@example.com"));
        deliveries.saveCompletedDelivery(new CompletedDelivery(4, "courier.two@example.com"));
        // Casey delivered order 4 and is now carrying order 3
        couriers.add(new CourierProfile("courier.two@example.com", new Location(1, 1), CourierState.CARRYING,
                3L, List.of()));
    }

    public static void main(String[] args) {
        ViewOrderHistoryTest test = new ViewOrderHistoryTest();
        test.checkScopes();
        test.checkEntries();
        test.checkLedger();
        test.checkRefusals();
        test.checkCouriersSeeNoCharges();
        test.checkSummaries();
        test.checkCouriers();
        System.out.println("ViewOrderHistoryTest passed");
    }

    private void checkScopes() {
        checkSees("alice@example.com", 1, 3);
        checkSees("bob@example.com", 2, 4);
        checkSees("north@example.com", 1, 2);
        checkSees("south@example.com", 3, 4);
        checkSees("courier@example.com", 1);
        checkSees("courier.two@example.com", 4);
        checkSees("operator@example.com", 1, 2, 3, 4);
        checkSees("  Alice@Example.com ", 1, 3);
    }

    private void checkEntries() {
        ViewOrderHistory.Entry delivered = history.view("alice@example.com").orders().get(0);
        Order stored = orders.findById(1);
        check(delivered.state() == OrderState.DELIVERED && delivered.restaurantName().equals("North Cafe"),
                "an entry shows the order's restaurant and state");
        check(delivered.updatedAt().equals(stored.history().get(stored.history().size() - 1).occurredAt()),
                "an entry shows the time of the last state change");
        check(delivered.totalCents() == billing.findByOrderId(1).ledgerEntry().totalCents(),
                "a billed order shows its charged total");
        check(history.view("bob@example.com").orders().get(0).totalCents() == null,
                "an order that is not billed yet has no total");
    }

    private void checkLedger() {
        List<LedgerEntry> ledger = history.view("operator@example.com").ledger();
        check(ledger.size() == 2 && ledger.get(0).orderId() == 1 && ledger.get(1).orderId() == 4,
                "the operator sees one ledger entry per billed order");
        check(ledger.get(0).entryId() == 1 && ledger.get(1).entryId() == 2, "the ledger is in the order it was written");
        check(ledger.get(0).timeOf(OrderState.DELIVERED) != null, "a ledger entry shows when the order was delivered");
        for (String email : List.of("alice@example.com", "north@example.com", "courier@example.com")) {
            check(history.view(email).ledger().isEmpty(), email + " does not get the ledger");
        }
    }

    private void checkRefusals() {
        for (String email : new String[] {null, " ", "nobody@example.com"}) {
            ViewOrderHistory.Result result = history.view(email);
            check(result.refusal() != null && result.refusal().status() == AuthorizationResult.Status.UNAUTHENTICATED
                    && result.orders().isEmpty() && result.ledger().isEmpty(), "no history without an account");
        }
    }

    private void checkCouriersSeeNoCharges() {
        ViewOrderHistory.Entry carried = history.view("courier@example.com").orders().get(0);
        check(carried.orderId() == 1 && carried.totalCents() == null, "a courier's history leaves out the charge");
        checkRefused("courier@example.com", 1, AuthorizationResult.Status.FORBIDDEN,
                "a courier cannot open the summary of an order they delivered");
    }

    private void checkSummaries() {
        check(history.summary("alice@example.com", 1).summary().equals(billing.findByOrderId(1).summary()),
                "a customer opens the summary of their own order");
        check(history.summary("north@example.com", 1).summary() != null, "a restaurant opens its own order's summary");
        check(history.summary("operator@example.com", 4).summary() != null, "the operator opens any summary");

        String hidden = history.summary("alice@example.com", 999).refusal().reason();
        checkRefused("alice@example.com", 4, AuthorizationResult.Status.NOT_FOUND_OR_INACCESSIBLE,
                "a customer cannot open another customer's summary");
        check(history.summary("alice@example.com", 4).refusal().reason().equals(hidden),
                "another customer's order looks the same as a missing one");
        checkRefused("south@example.com", 1, AuthorizationResult.Status.NOT_FOUND_OR_INACCESSIBLE,
                "a restaurant cannot open another restaurant's summary");
        checkRefused("bob@example.com", 2, AuthorizationResult.Status.NOT_FOUND_OR_INACCESSIBLE,
                "an order that is not delivered has no summary yet");
        checkRefused("nobody@example.com", 1, AuthorizationResult.Status.UNAUTHENTICATED,
                "no summary without an account");
    }

    private void checkCouriers() {
        List<ViewOrderHistory.Entry> all = history.view("operator@example.com").orders();
        check("Robin".equals(all.get(0).courierName()), "a delivered order shows the courier who delivered it");
        check(all.get(1).courierName() == null, "a placed order has no courier yet");
        check("Casey".equals(all.get(2).courierName()), "an order being carried shows its courier");
        check("Casey".equals(all.get(3).courierName()), "the courier who delivered stays after they take a new order");
        List<ViewOrderHistory.Entry> alice = history.view("alice@example.com").orders();
        check("Robin".equals(alice.get(0).courierName()) && "Casey".equals(alice.get(1).courierName()),
                "a customer sees who is bringing or brought their order");
        check("Robin".equals(history.view("north@example.com").orders().get(0).courierName()),
                "a restaurant sees who delivered its order");
    }

    private void checkRefused(String email, long orderId, AuthorizationResult.Status status, String message) {
        ViewOrderHistory.SummaryResult result = history.summary(email, orderId);
        check(result.summary() == null && result.refusal() != null && result.refusal().status() == status, message);
    }

    private void checkSees(String email, long... expected) {
        ViewOrderHistory.Result result = history.view(email);
        check(result.refusal() == null, email + " may view history");
        List<Long> ids = new ArrayList<>();
        result.orders().forEach(entry -> ids.add(entry.orderId()));
        List<Long> wanted = new ArrayList<>();
        for (long id : expected) wanted.add(id);
        check(ids.equals(wanted), email + " sees orders " + wanted + ", got " + ids);
    }

    private void addOrder(long id, String customer, String restaurant, OrderState state) {
        List<StateTransition> transitions = List.of(StateTransition.create(null, "PLACED"),
                StateTransition.create("PLACED", state.name()));
        orders.save(new Order(id, customer, restaurant, List.of(new OrderLine("Fries", 2, 499)), state, "", transitions));
    }

    private void bill(long id) {
        Order order = orders.findById(id);
        Fare fare = FARES.price(order.lines());
        LedgerEntry entry = new LedgerEntry(billing.nextLedgerEntryId(), id, order.state(), order.history(), fare,
                Instant.now());
        billing.saveIfAbsent(new BillingRecord(new OrderSummary(id, order.customerId(), order.restaurantName(),
                order.lines(), fare, entry.timeOf(OrderState.DELIVERED)), entry));
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
