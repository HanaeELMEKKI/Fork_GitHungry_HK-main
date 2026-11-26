package application.restaurant;

import application.order.AcceptOrder;
import application.order.MarkReady;
import application.order.Orders;
import application.order.PlaceOrder;
import application.order.RestaurantOrderInvoker;
import application.order.StartPreparing;
import application.order.ViewRestaurantLocations;
import domain.common.Location;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.restaurant.MenuItem;
import domain.restaurant.MenuItemStatus;
import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;
import technicalservices.persistence.Database;
import technicalservices.persistence.InMemoryRestaurantRepository;
import technicalservices.persistence.RestaurantRepository;

import java.util.List;

// Run from the repository root: python test/run_tests.py
public final class ChangeRestaurantStatusTest {

    private static final Location LOCATION = new Location(45.503, -73.587);

    private static final List<MenuItem> MENU = List.of(
            new MenuItem("cafe-fries", "Fries", 499, MenuItemStatus.AVAILABLE),
            new MenuItem("cafe-pita", "Pita", 1299, MenuItemStatus.SOLD_OUT));

    private ChangeRestaurantStatusTest() {}

    public static void main(String[] args) {
        checkTransitions();
        checkInvalidRequests();
        checkConflicts();
        checkSharedDatabase();
        System.out.println("ChangeRestaurantStatusTest passed");
    }

    private static void checkTransitions() {
        RecordingRepository repository = new RecordingRepository();
        Restaurant original = new Restaurant("Cafe", RestaurantStatus.OPEN, MENU, LOCATION);
        repository.add(original);
        ChangeRestaurantStatus service = new ChangeRestaurantStatus(repository);

        var paused = service.pause("Cafe");
        checkSuccess(paused, repository, RestaurantStatus.PAUSED);
        check(repository.replacements == 1, "pause writes through the supplied repository");
        check(original.status() == RestaurantStatus.OPEN, "original snapshot remains immutable");
        var pausedAgain = service.pause("Cafe");
        check(pausedAgain.errors().isEmpty() && pausedAgain.restaurant() == paused.restaurant(),
                "already paused returns the existing snapshot");
        check(repository.replacements == 1, "already paused does not write");

        var reopened = service.reopen("Cafe");
        checkSuccess(reopened, repository, RestaurantStatus.OPEN);
        check(repository.replacements == 2, "reopen writes through the supplied repository");
        var reopenedAgain = service.reopen("Cafe");
        check(reopenedAgain.errors().isEmpty() && reopenedAgain.restaurant() == reopened.restaurant(),
                "already open returns the existing snapshot");
        check(repository.replacements == 2, "already open does not write");

        Restaurant closed = new Restaurant("Closed Cafe", RestaurantStatus.CLOSED, MENU, LOCATION);
        repository.add(closed);
        var explicitReopen = service.reopen("Closed Cafe");
        check(explicitReopen.errors().isEmpty() && explicitReopen.restaurant().status() == RestaurantStatus.OPEN,
                "closed restaurant supports explicit reopening");
        check(repository.findByName("Closed Cafe") == explicitReopen.restaurant(), "closed reopening is stored");
        check(explicitReopen.restaurant().name().equals(closed.name())
                && explicitReopen.restaurant().items().equals(closed.items()), "closed reopening preserves name and menu");
        check(LOCATION.equals(explicitReopen.restaurant().location()), "closed reopening preserves coordinates");
        for (int i = 0; i < 3; i++) {
            checkSuccess(service.pause("Cafe"), repository, RestaurantStatus.PAUSED);
            checkSuccess(service.reopen("Cafe"), repository, RestaurantStatus.OPEN);
        }
        check(repository.findAll().size() == 2, "updates never add duplicate restaurants");
    }

    private static void checkSuccess(ChangeRestaurantStatus.Result result, RestaurantRepository repository,
                                     RestaurantStatus status) {
        check(result.errors().isEmpty() && result.restaurant() != null, "status change succeeds");
        Restaurant stored = repository.findByName("Cafe");
        check(stored == result.restaurant() && stored.status() == status, "returned status is stored");
        check(stored.name().equals("Cafe") && stored.items().equals(MENU),
                "name, item IDs, prices and availability are preserved");
        check(LOCATION.equals(stored.location()), "status changes preserve the exact location");
        var location = new ViewRestaurantLocations(repository).view().stream()
                .filter(entry -> entry.restaurantId().equals("Cafe")).findFirst().orElseThrow();
        check(location.latitude().equals(LOCATION.latitude()) && location.longitude().equals(LOCATION.longitude()),
                "the map still receives the restaurant's coordinates after every status change");
    }

    private static void checkInvalidRequests() {
        RecordingRepository repository = new RecordingRepository();
        Restaurant closed = new Restaurant("Closed Cafe", RestaurantStatus.CLOSED, MENU, LOCATION);
        repository.add(closed);
        List<Restaurant> before = repository.findAll();
        ChangeRestaurantStatus service = new ChangeRestaurantStatus(repository);
        checkFailure(service.pause("Closed Cafe"), "status", "Closed restaurants cannot be paused.");
        for (String name : new String[] { null, "", " \t\n", "Missing Cafe" }) {
            String message = name == null || name.isBlank()
                    ? "Restaurant name is required." : "Restaurant was not found.";
            checkFailure(service.pause(name), "restaurant-name", message);
            checkFailure(service.reopen(name), "restaurant-name", message);
        }
        check(repository.replacements == 0, "invalid requests do not attempt a replacement");
        check(repository.findAll().equals(before) && repository.findByName("Closed Cafe") == closed,
                "failed requests preserve stored restaurants");
    }

    private static void checkFailure(ChangeRestaurantStatus.Result result, String field, String message) {
        check(result.restaurant() == null && result.errors().size() == 1, "failure returns errors and no restaurant");
        check(result.errors().get(0).field().equals(field) && result.errors().get(0).message().equals(message),
                "failure provides a clear field and message");
    }

    private static void checkConflicts() {
        for (RestaurantStatus initial : RestaurantStatus.values()) {
            RecordingRepository repository = new RecordingRepository();
            Restaurant original = new Restaurant("Cafe", initial, MENU, LOCATION);
            repository.add(original);
            Restaurant changedMenu = original.withItem(
                    new MenuItem("cafe-fries", "Fries", 599, MenuItemStatus.SOLD_OUT));
            Restaurant newer = new Restaurant("Cafe", RestaurantStatus.CLOSED, changedMenu.items(), LOCATION);
            repository.concurrentChange = newer;
            ChangeRestaurantStatus service = new ChangeRestaurantStatus(repository);
            var result = initial == RestaurantStatus.OPEN ? service.pause("Cafe") : service.reopen("Cafe");
            checkFailure(result, "status", "Restaurant was updated by another operation. Try again.");
            check(repository.replacements == 1 && repository.findByName("Cafe") == newer,
                    "stale status change cannot overwrite a newer status or menu");
        }
    }

    private static void checkSharedDatabase() {
        Database database = Database.getInstance();
        RestaurantRepository restaurants = database.restaurants();
        Restaurant original = restaurants.findByName("Boustan");
        check(original != null && original.status() == RestaurantStatus.OPEN, "seeded Boustan starts open");
        ChangeRestaurantStatus service = new ChangeRestaurantStatus(restaurants);
        List<OrderLine> lines = List.of(new OrderLine("Fries", 1, 499));
        var orders = database.orders();
        var queue = Orders.queue();
        var invoker = RestaurantOrderInvoker.shared();
        try {
            var placed = PlaceOrder.place("status-test-customer", "Boustan", lines);
            check(placed.errors().isEmpty(), "order can be placed before pausing");
            String id = String.valueOf(placed.order().id());
            var accepted = invoker.execute(new AcceptOrder("Boustan", id));
            check(accepted.errors().isEmpty() && accepted.order().state() == OrderState.ACCEPTED,
                    "existing service accepts order before pausing");
            List<Order> beforePause = orders.findByRestaurant("Boustan");
            List<Long> queueBeforePause = queue.orders("Boustan");

            check(service.pause("Boustan").errors().isEmpty(), "shared restaurant can be paused");
            check(restaurants.findByName("Boustan").status() == RestaurantStatus.PAUSED, "shared status is paused");
            check(original.location().equals(restaurants.findByName("Boustan").location()), "pause preserves seeded coordinates");
            check(orders.findByRestaurant("Boustan").equals(beforePause)
                    && queue.orders("Boustan").equals(queueBeforePause), "pause preserves orders and preparation queue");
            var blocked = PlaceOrder.place("status-test-customer", "Boustan", lines);
            check(blocked.order() == null && blocked.errors().size() == 1
                    && blocked.errors().get(0).field().equals("restaurant-name"), "paused restaurant rejects new orders");
            check(orders.findByRestaurant("Boustan").equals(beforePause), "rejected placement stores nothing");

            var preparing = invoker.execute(new StartPreparing("Boustan", id));
            check(preparing.errors().isEmpty() && preparing.order().state() == OrderState.PREPARING,
                    "accepted order can prepare while restaurant is paused");
            var ready = invoker.execute(new MarkReady("Boustan", id));
            check(ready.errors().isEmpty() && ready.order().state() == OrderState.READY,
                    "preparing order can become ready while restaurant is paused");
            check(restaurants.findByName("Boustan").status() == RestaurantStatus.PAUSED,
                    "processing existing orders does not reopen restaurant");

            List<Order> beforeReopen = orders.findByRestaurant("Boustan");
            List<Long> queueBeforeReopen = queue.orders("Boustan");
            var reopened = service.reopen("Boustan");
            check(reopened.errors().isEmpty() && reopened.restaurant().status() == RestaurantStatus.OPEN,
                    "shared restaurant can reopen");
            check(original.location().equals(reopened.restaurant().location()), "reopen preserves seeded coordinates");
            check(orders.findByRestaurant("Boustan").equals(beforeReopen)
                    && queue.orders("Boustan").equals(queueBeforeReopen), "reopen preserves orders and queue");
            var afterReopen = PlaceOrder.place("status-test-customer", "Boustan", lines);
            check(afterReopen.errors().isEmpty() && afterReopen.order().state() == OrderState.PLACED,
                    "new valid order is accepted after reopening");
            check(orders.findById(ready.order().id()) == ready.order(), "completed order remains unchanged");
            check(restaurants.findByName("Boustan").items().equals(original.items()), "shared menu is unchanged");
            check(Database.getInstance() == database, "database remains the existing singleton");
        } finally {
            Restaurant current = restaurants.findByName("Boustan");
            check(restaurants.replace(current, original), "restore original restaurant snapshot");
        }
        check(restaurants.findByName("Boustan") == original, "shared restaurant is restored after test");
    }

    // Test-only wrapper: records writes and can insert a real newer snapshot just before replace.
    private static final class RecordingRepository implements RestaurantRepository {
        private final RestaurantRepository delegate = new InMemoryRestaurantRepository();
        private int replacements;
        private Restaurant concurrentChange;

        @Override
        public boolean add(Restaurant restaurant) { return delegate.add(restaurant); }

        @Override
        public Restaurant findByName(String name) { return delegate.findByName(name); }

        @Override
        public List<Restaurant> findAll() { return delegate.findAll(); }

        @Override
        public void clear() { delegate.clear(); }

        @Override
        public boolean replace(Restaurant expected, Restaurant replacement) {
            replacements++;
            if (concurrentChange != null) {
                check(delegate.replace(expected, concurrentChange), "simulate a concurrent restaurant update");
                concurrentChange = null;
            }
            return delegate.replace(expected, replacement);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
