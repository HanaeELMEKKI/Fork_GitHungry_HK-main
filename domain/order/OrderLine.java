package domain.order;

public record OrderLine(String itemName, int quantity, int unitPriceCents) {}
