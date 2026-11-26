package application.delivery;

import domain.delivery.CourierOffers;
import domain.delivery.CourierProfile;
import technicalservices.persistence.CourierRepository;
import technicalservices.persistence.Database;
import technicalservices.persistence.OrderRepository;

import java.util.Objects;

public final class RespondToOffer {
    private final OrderRepository orders;
    private final CourierRepository couriers;
    private final CourierOffers offers;
    private final AutomaticDispatch dispatcher;

    public RespondToOffer(OrderRepository orders, CourierRepository couriers, CourierOffers offers,
                          AutomaticDispatch dispatcher) {
        this.orders = Objects.requireNonNull(orders);
        this.couriers = Objects.requireNonNull(couriers);
        this.offers = Objects.requireNonNull(offers);
        this.dispatcher = Objects.requireNonNull(dispatcher);
    }

    public static RespondToOffer shared() {
        Database database = Database.getInstance();
        return new RespondToOffer(database.orders(), database.couriers(), database.courierOffers(),
                AutomaticDispatch.shared());
    }

    public Result accept(String courierEmail) {
        synchronized (orders) {
            synchronized (couriers) {
                CourierProfile courier = couriers.findByAccountEmail(courierEmail);
                Long orderId = courier == null ? null : offers.orderFor(courier.courierId());
                if (orderId == null) return new Result(null, "You have no order offer.");
                CourierProfile.Transition transition = courier.assign(orderId);
                if (!transition.errors().isEmpty() || !couriers.replace(courier, transition.courier())) {
                    throw new IllegalStateException("Could not persist the accepted offer.");
                }
                offers.remove(courier.courierId());
                return new Result(orderId, null);
            }
        }
    }

    public Result decline(String courierEmail) {
        synchronized (orders) {
            synchronized (couriers) {
                CourierProfile courier = couriers.findByAccountEmail(courierEmail);
                Long orderId = courier == null ? null : offers.orderFor(courier.courierId());
                if (orderId == null) return new Result(null, "You have no order offer.");
                CourierProfile.Transition transition = courier.goOffDuty();
                if (!transition.errors().isEmpty() || !couriers.replace(courier, transition.courier())) {
                    throw new IllegalStateException("Could not persist the declined offer.");
                }
                offers.remove(courier.courierId());
                dispatcher.dispatch(orderId);
                return new Result(orderId, null);
            }
        }
    }

    public record Result(Long orderId, String reason) {}
}
