package technicalservices.persistence;

import domain.delivery.Assignment;
import domain.delivery.CompletedDelivery;
import domain.delivery.DispatchQueueEntry;
import domain.delivery.HandoffRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class InMemoryDeliveryRepository implements DeliveryRepository {
    private final List<Assignment> assignments = new ArrayList<>();
    private final List<DispatchQueueEntry> queue = new ArrayList<>();
    private final List<CompletedDelivery> completed = new ArrayList<>();
    private final List<HandoffRecord> handoffs = new ArrayList<>();

    public synchronized Assignment assignmentForCourier(String courierId) {
        return assignments.stream().filter(a -> a.courierId().equals(courierId)).findFirst().orElse(null);
    }
    public synchronized Assignment assignmentForOrder(long orderId) {
        return assignments.stream().filter(a -> a.orderId() == orderId).findFirst().orElse(null);
    }
    public synchronized List<Assignment> findAssignments() { return List.copyOf(assignments); }
    public synchronized void saveAssignment(Assignment assignment) {
        removeAssignmentForOrder(assignment.orderId());
        assignments.removeIf(a -> a.courierId().equals(assignment.courierId()));
        assignments.add(assignment);
    }
    public synchronized boolean removeAssignmentForOrder(long orderId) {
        return assignments.removeIf(a -> a.orderId() == orderId);
    }
    public synchronized List<DispatchQueueEntry> findDispatchQueue() { return List.copyOf(queue); }
    public synchronized void enqueue(DispatchQueueEntry entry) {
        Objects.requireNonNull(entry, "entry");
        if (queue.stream().anyMatch(e -> e.orderId() == entry.orderId())) throw new IllegalArgumentException("Order is already queued.");
        queue.add(entry);
    }
    public synchronized boolean removeFromDispatchQueue(long orderId) { return queue.removeIf(e -> e.orderId() == orderId); }
    public synchronized void saveCompletedDelivery(CompletedDelivery delivery) {
        Objects.requireNonNull(delivery, "delivery");
        for (CompletedDelivery stored : completed) {
            if (stored.orderId() == delivery.orderId()) {
                if (stored.equals(delivery)) return;
                throw new IllegalArgumentException("Order already has a different completed delivery.");
            }
        }
        completed.add(delivery);
    }
    public synchronized List<CompletedDelivery> findCompletedDeliveries() { return List.copyOf(completed); }
    public synchronized void saveHandoff(HandoffRecord record) {
        Objects.requireNonNull(record, "record");
        for (HandoffRecord stored : handoffs) {
            if (stored.orderId() == record.orderId() && stored.type() == record.type()) {
                if (stored.equals(record)) return;
                throw new IllegalArgumentException("Order already has a different handoff of this type.");
            }
        }
        handoffs.add(record);
    }
    public synchronized List<HandoffRecord> findHandoffsForOrder(long orderId) {
        return handoffs.stream().filter(record -> record.orderId() == orderId).toList();
    }
    public synchronized List<HandoffRecord> findAllHandoffs() { return List.copyOf(handoffs); }
    public synchronized void clear() {
        assignments.clear();
        queue.clear();
        completed.clear();
        handoffs.clear();
    }
}
