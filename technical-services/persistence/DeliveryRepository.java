package technicalservices.persistence;

import domain.delivery.Assignment;
import domain.delivery.CompletedDelivery;
import domain.delivery.DispatchQueueEntry;
import domain.delivery.HandoffRecord;

import java.util.List;

/** Persistence adapter for DLV state; ordering is retained by findDispatchQueue. */
public interface DeliveryRepository {
    Assignment assignmentForCourier(String courierId);
    Assignment assignmentForOrder(long orderId);
    List<Assignment> findAssignments();
    /**
     * Replaces assignments matching either the order or courier, preserving the existing contract.
     * This can remove two different assignments; callers must coordinate courier state separately.
     */
    void saveAssignment(Assignment assignment);
    boolean removeAssignmentForOrder(long orderId);
    List<DispatchQueueEntry> findDispatchQueue();
    void enqueue(DispatchQueueEntry entry);
    boolean removeFromDispatchQueue(long orderId);
    /** An identical repeat is ignored; a different courier for the same order is rejected. */
    void saveCompletedDelivery(CompletedDelivery delivery);
    List<CompletedDelivery> findCompletedDeliveries();

    /**
     * Stores one handoff per order and type. An identical repeat is ignored; conflicting data
     * is rejected. Callers validate the lifecycle and supply the actual handoff timestamp.
     */
    void saveHandoff(HandoffRecord record);
    /** Returns an immutable snapshot in insertion order. */
    List<HandoffRecord> findHandoffsForOrder(long orderId);
    /** Returns an immutable snapshot in insertion order. */
    List<HandoffRecord> findAllHandoffs();

    // Removes every assignment, queued entry, completed delivery and handoff, used by simulator reset
    void clear();
}
