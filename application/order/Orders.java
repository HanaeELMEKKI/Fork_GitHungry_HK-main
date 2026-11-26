package application.order;

import domain.order.PreparationQueue;
import technicalservices.persistence.Database;
import technicalservices.persistence.OrderRepository;

// Supplies the order repository and preparation queue from the shared database to the existing static use cases.
public final class Orders {

    private Orders() {}

    public static OrderRepository repository() {
        return Database.getInstance().orders();
    }

    public static PreparationQueue queue() {
        return Database.getInstance().preparationQueue();
    }
}
