package application.delivery;

import domain.common.Location;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.delivery.DispatchQueue;
import domain.order.Order;
import technicalservices.persistence.CourierRepository;
import technicalservices.persistence.Database;
import technicalservices.persistence.OrderRepository;

import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

/** Read-only DLV query. It only projects persisted delivery state; it never dispatches. */
public final class ViewDeliveryMapData {
    private final CourierRepository couriers;
    private final DispatchQueue dispatchQueue;
    private final OrderRepository orders;

    public ViewDeliveryMapData(CourierRepository couriers, DispatchQueue dispatchQueue, OrderRepository orders) {
        this.couriers = Objects.requireNonNull(couriers);
        this.dispatchQueue = Objects.requireNonNull(dispatchQueue);
        this.orders = Objects.requireNonNull(orders);
    }
    public static ViewDeliveryMapData shared() {
        Database database = Database.getInstance();
        return new ViewDeliveryMapData(database.couriers(), database.dispatchQueue(), database.orders());
    }

    public Snapshot view() {
        List<CourierLocation> courierData = couriers.findAll().stream().map(this::courierData).toList();
        List<Long> entries = dispatchQueue.orderIds();
        List<DispatchQueueLocation> queueData = IntStream.range(0, entries.size())
                .mapToObj(index -> queueData(entries.get(index), index + 1))
                .toList();
        return new Snapshot(courierData, queueData);
    }

    private CourierLocation courierData(CourierProfile courier) {
        Location location = courier.location();
        String dutyStatus = courier.state() == CourierState.OFFLINE ? "OFF_DUTY" : "ON_DUTY";
        return new CourierLocation(courier.courierId(), dutyStatus, courier.state().name(),
                location.latitude(), location.longitude(),
                courier.assignedOrderId() == null ? null : courier.assignedOrderId().toString());
    }

    private DispatchQueueLocation queueData(long orderId, int queuePosition) {
        Order order = orders.findById(orderId);
        return new DispatchQueueLocation(Long.toString(orderId), order == null ? null : order.restaurantName(),
                "QUEUED", null, queuePosition);
    }

    public record Snapshot(List<CourierLocation> couriers, List<DispatchQueueLocation> dispatchQueue) {
        public Snapshot { couriers = List.copyOf(couriers); dispatchQueue = List.copyOf(dispatchQueue); }
    }
    public record CourierLocation(String courierId, String dutyStatus, String deliveryState,
                                  Double latitude, Double longitude, String assignedOrderId) {}
    public record DispatchQueueLocation(String orderId, String restaurantId, String queueStatus,
                                        String assignedCourierId, int queuePosition) {}
}
