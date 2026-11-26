package application.simulator;

import application.order.ManageMenu;
import application.order.PlaceOrder;
import application.reg.RegisterAccount;
import application.restaurant.ChangeRestaurantStatus;
import application.security.AuthorizationResult;
import domain.delivery.CourierProfile;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.restaurant.MenuItemStatus;
import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;
import technicalservices.persistence.Database;

import java.util.List;

// Changes the seeded state the way a demo would, then checks that only the operator can reset it
// and that a reset brings back exactly the starting data.
//
// Run from the repository root:
//   python3 test/run_tests.py
public final class ResetSimulatorTest {

    private ResetSimulatorTest() {}

    public static void main(String[] args) {
        Database database = Database.getInstance();
        List<Restaurant> seededRestaurants = database.restaurants().findAll();
        List<CourierProfile> seededCouriers = database.couriers().findAll();
        int seededAccounts = database.accounts().findAll().size();

        check(RegisterAccount.register("customer", "", "Test", "User", "new@demo.example",
                "fictional-pass-343", "fictional-pass-343").isEmpty(), "a new customer registers");
        PlaceOrder.Result placed = PlaceOrder.place("customer@demo.example", "Boustan",
                List.of(new OrderLine("Shawarma", 1, 1299)));
        check(placed.errors().isEmpty(), "an order is placed, got " + placed.errors());
        check(ManageMenu.setItemStatus("Boustan", "boustan-shawarma", MenuItemStatus.SOLD_OUT).errors().isEmpty(),
                "an item is marked sold out");
        check(ChangeRestaurantStatus.shared().pause("Boustan").errors().isEmpty(), "Boustan is paused");
        CourierProfile courier = seededCouriers.get(0);
        CourierProfile moved = courier.state() == domain.delivery.CourierState.OFFLINE
                ? courier.goOnDuty().courier() : courier.goOffDuty().courier();
        check(database.couriers().replace(courier, moved), "a courier changes duty");
        database.dispatchQueue().enqueue(placed.order().id());

        for (String email : List.of("customer@demo.example", "restaurant@demo.example", "courier@demo.example")) {
            AuthorizationResult refused = ResetSimulator.shared().reset(email);
            check(refused != null && refused.status() == AuthorizationResult.Status.FORBIDDEN,
                    "only the operator can reset: " + email);
        }
        check(database.orders().findById(placed.order().id()) != null, "a refused reset changes nothing");

        check(ResetSimulator.shared().reset("operator@demo.example") == null, "the operator can reset");
        check(database.orders().findById(placed.order().id()) == null
                && database.orders().findByRestaurant("Boustan").isEmpty(), "orders are removed");
        check(database.orders().nextId() == 1, "order ids start again from 1");
        check(database.preparationQueue().orders("Boustan").isEmpty(), "preparation queues are empty");
        check(database.dispatchQueue().orderIds().isEmpty(), "the dispatch queue is empty");
        check(database.deliveries().findAssignments().isEmpty() && database.billing().findAll().isEmpty(),
                "no assignments or billing records are left");
        check(database.couriers().findAll().equals(seededCouriers), "couriers are back to their seeded state");
        check(application.delivery.ViewDeliveryMapData.shared().view().couriers().size() == seededCouriers.size(),
                "the map shows the seeded couriers from the authoritative courier store");
        check(database.restaurants().findAll().equals(seededRestaurants), "restaurants and menus are back to the seed");
        check(database.restaurants().findByName("Boustan").status() == RestaurantStatus.OPEN, "Boustan is open again");
        check(database.accounts().findByEmail("new@demo.example") == null, "accounts made during the demo are removed");
        check(database.accounts().findAll().size() == seededAccounts
                && database.accounts().findByEmail("operator@demo.example") != null, "seeded accounts are back");

        check(ResetSimulator.shared().reset("operator@demo.example") == null
                && database.restaurants().findAll().equals(seededRestaurants), "a second reset gives the same state");

        System.out.println("ResetSimulatorTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
