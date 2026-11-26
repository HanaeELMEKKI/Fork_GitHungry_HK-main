(async function () {
  const page = window.GitHungryPage;
  const api = window.GitHungryApi;
  if (!(await page.requireSession("customer"))) return;
  const container = document.getElementById("orders");
  const refresh = document.getElementById("refresh-orders");
  let busy = false;

  async function load(version) {
    const result = await api.get("/api/orders/mine");
    if (!Array.isArray(result.orders))
      throw new Error("The server returned an invalid order list.");
    if (!window.GitHungryDashboard.isRefreshCurrent("orders", version)) return;
    const cards = result.orders.map(function (order) {
      const card = page.element("article", "order-card");
      const top = page.element("div", "order-top");
      top.append(
        page.element(
          "span",
          "order-id",
          "Order #" + order.orderId + " - " + order.restaurantName,
        ),
        page.element("span", "badge badge-" + order.state, order.state),
      );
      card.append(
        top,
        page.element(
          "p",
          "order-lines",
          order.lines
            .map(function (line) {
              return line.quantity + " x " + line.itemName;
            })
            .join(", "),
        ),
      );
      if (order.rejectionReason)
        card.appendChild(
          page.element("p", "order-lines", "Reason: " + order.rejectionReason),
        );
      if (order.state === "placed") {
        const bottom = page.element("div", "order-bottom");
        const cancel = page.element("button", "cancel-btn", "Cancel order");
        cancel.type = "button";
        cancel.dataset.orderId = order.orderId;
        bottom.appendChild(cancel);
        card.appendChild(bottom);
      }
      return card;
    });
    container.replaceChildren(...cards);
        document.getElementById("empty-orders").hidden = cards.length !== 0;
  }

  window.GitHungryDashboard.registerRefresh("orders", load);

  async function run(button) {
    if (busy) return;
    busy = true;
    refresh.disabled = true;
    container.querySelectorAll("button").forEach(function (node) {
      node.disabled = true;
    });
    try {
      if (button) {
        const result = await page.command(
          "CANCEL_ORDER",
          "/api/orders/cancel",
          { "order-id": button.dataset.orderId },
          "Order cancelled",
        );
        page.message("Order #" + result.orderId + ": " + result.state);
        // The shared DASH coordinator now reloads the authoritative order list.
      } else {
        page.message("Loading orders...");
      }
      if (!button) await load();
      if (!button) page.message("");
    } catch (failure) {
      page.error(button ? "CANCEL_ORDER" : "VIEW_MY_ORDERS", failure);
    } finally {
      busy = false;
      refresh.disabled = false;
      container.querySelectorAll("button").forEach(function (node) {
        node.disabled = false;
      });
    }
  }

  container.addEventListener("click", function (event) {
    const button = event.target.closest("button[data-order-id]");
    if (button) return run(button);
  });
  refresh.addEventListener("click", function () {
    run(null);
  });
  await run(null);
})();
