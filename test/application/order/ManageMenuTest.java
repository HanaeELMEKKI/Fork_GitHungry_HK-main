package application.order;

import domain.order.OrderLine;
import domain.restaurant.MenuError;
import domain.restaurant.MenuItem;
import domain.restaurant.MenuItemStatus;
import technicalservices.persistence.Database;

import java.util.List;

// Checks that restaurant staff can edit their menu and that sold-out items cannot be ordered.
//
// Run from the repository root:
//   javac -d target domain/reg/*.java domain/order/*.java domain/restaurant/*.java technical-services/persistence/*.java application/order/*.java test/application/order/ManageMenuTest.java
//   java -cp target application.order.ManageMenuTest
public final class ManageMenuTest {

    private ManageMenuTest() {}

    public static void main(String[] args) {
        ManageMenu.Result soldOut = ManageMenu.setItemStatus("Boustan", "boustan-fries", MenuItemStatus.SOLD_OUT);
        check(soldOut.errors().isEmpty() && soldOut.item().soldOut(), "item is marked sold out, got " + soldOut);
        check(stored("boustan-fries").soldOut(), "sold-out status is saved");
        check(!orderFries().errors().isEmpty(), "sold-out item cannot be ordered");

        ManageMenu.Result available = ManageMenu.setItemStatus("Boustan", "boustan-fries", MenuItemStatus.AVAILABLE);
        check(available.errors().isEmpty() && !stored("boustan-fries").soldOut(), "item is available again");
        check(orderFries().errors().isEmpty(), "available item can be ordered again");

        ManageMenu.Result edited = ManageMenu.updateItem("Boustan", "boustan-fries", "Garlic Fries", 599,
                MenuItemStatus.AVAILABLE);
        check(edited.errors().isEmpty(), "item is edited, got " + edited.errors());
        check(stored("boustan-fries").name().equals("Garlic Fries") && stored("boustan-fries").priceCents() == 599,
                "new name and price are saved");

        ManageMenu.Result added = ManageMenu.addItem("Boustan", "Chicken Plate", 1699);
        check(added.errors().isEmpty() && added.item().id().equals("boustan-4"), "item is added, got " + added);
        check(stored("boustan-4").status() == MenuItemStatus.AVAILABLE, "new item starts as available");

        check(isSingleError(ManageMenu.addItem("Boustan", "chicken plate", 1699).errors(), "name"),
                "duplicate name is rejected");
        check(isSingleError(ManageMenu.addItem("Boustan", " ", 1699).errors(), "name"), "blank name is rejected");
        check(isSingleError(ManageMenu.addItem("Boustan", "Salad", -1).errors(), "price"),
                "negative price is rejected");
        check(isSingleError(ManageMenu.updateItem("Boustan", "boustan-fries", "Garlic Fries", 599, null).errors(),
                "status"), "missing status is rejected");
        check(isSingleError(ManageMenu.setItemStatus("Boustan", "no-such-item", MenuItemStatus.SOLD_OUT).errors(),
                "item-id"), "unknown item is rejected");
        check(isSingleError(ManageMenu.setItemStatus("Nowhere", "boustan-fries", MenuItemStatus.SOLD_OUT).errors(),
                "restaurant-name"), "unknown restaurant is rejected");
        check(Database.getInstance().restaurants().findByName("Boustan").items().size() == 4,
                "rejected changes are not saved");

        System.out.println("ManageMenuTest passed");
    }

    private static PlaceOrder.Result orderFries() {
        return PlaceOrder.place("customer-1", "Boustan", List.of(new OrderLine("Fries", 1, 499)));
    }

    private static MenuItem stored(String itemId) {
        return Database.getInstance().restaurants().findByName("Boustan").findItem(itemId);
    }

    private static boolean isSingleError(List<MenuError> errors, String field) {
        return errors.size() == 1 && errors.get(0).field().equals(field);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
