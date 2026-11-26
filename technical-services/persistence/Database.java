package technicalservices.persistence;

import domain.order.PreparationQueue;
import domain.delivery.CourierOffers;
import domain.delivery.DispatchQueue;
import domain.pricing.PricingConfig;
import technicalservices.config.CustomerLocations;
import technicalservices.config.PricingConfigLoader;
import technicalservices.config.SeedDataLoader;

import java.nio.file.Path;

// The application's in-memory database. There is only one instance, so every use case
// reads and writes the same accounts, restaurants, orders, delivery state and preparation queues.
public final class Database {

    private static final Path SEED_FILE = Path.of("technical-services/config/seed.properties");
    private static final Database INSTANCE = new Database();

    private final AccountRepository accounts = new InMemoryAccountRepository();
    private final BillingRepository billing = new InMemoryBillingRepository();
    private final CourierRepository couriers = new InMemoryCourierRepository();
    private final SessionRepository sessions = new InMemorySessionRepository();
    private final RestaurantRepository restaurants = new InMemoryRestaurantRepository();
    private final DeliveryRepository deliveries = new InMemoryDeliveryRepository();
    private final OrderRepository orders = new InMemoryOrderRepository();
    private final PreparationQueue preparationQueue = new PreparationQueue();
    private final DispatchQueue dispatchQueue = new DispatchQueue();
    private final CourierOffers courierOffers = new CourierOffers();
    private volatile CustomerLocations customerLocations;
    private final PricingConfig pricing = PricingConfigLoader.load(
            Path.of("technical-services/config/pricing.properties"));

    private Database() {
        loadSeed();
    }

    // Puts the simulator back in its starting state: everything created while it ran is removed and the
    // seed file is loaded again. The stores are emptied in place, since use cases keep references to them.
    // Sessions are kept, so seeded users stay logged in; a session of a removed account stops working.
    public synchronized void reset() {
        synchronized (orders) {
            synchronized (couriers) {
                orders.clear();
                preparationQueue.clear();
                dispatchQueue.clear();
                courierOffers.clear();
                deliveries.clear();
                billing.clear();
                couriers.clear();
                restaurants.clear();
                accounts.clear();
                loadSeed();
            }
        }
    }

    private void loadSeed() {
        customerLocations = SeedDataLoader.load(SEED_FILE, accounts, restaurants, couriers);
    }

    public static Database getInstance() {
        return INSTANCE;
    }

    public AccountRepository accounts() {
        return accounts;
    }

    public BillingRepository billing() {
        return billing;
    }

    public CourierRepository couriers() {
        return couriers;
    }

    public CustomerLocations customerLocations() {
        return customerLocations;
    }

    public SessionRepository sessions() {
        return sessions;
    }

    public RestaurantRepository restaurants() {
        return restaurants;
    }

    public DeliveryRepository deliveries() { return deliveries; }

    public OrderRepository orders() {
        return orders;
    }

    public PreparationQueue preparationQueue() {
        return preparationQueue;
    }

    // Read once at startup; the values do not change while the app runs.
    public PricingConfig pricing() {
        return pricing;
    }

    public DispatchQueue dispatchQueue() {
        return dispatchQueue;
    }

    public CourierOffers courierOffers() {
        return courierOffers;
    }

}
