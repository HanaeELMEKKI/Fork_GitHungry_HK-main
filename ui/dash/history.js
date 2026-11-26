// Pricing & History page: shows the orders the logged-in account may see, and the ledger for the operator
(async function () {
    const page = window.GitHungryPage;
    const dashboard = window.GitHungryDashboard;
    let identity;
    try {
        const result = await window.GitHungryApi.get("/api/session");
        identity = result.session;
    } catch (failure) {
        page.error("SESSION", failure);
        return;
    }
    if (!dashboard.isRefreshCurrent("history")) return;
    document.querySelector(".user-info span").textContent = identity.email;
    // Shows only the sections for this role
    document.getElementById("history-app").dataset.role = identity.role;

    function when(time) {
        if (!time) return "-";
        return new Date(time).toLocaleString("en-US",
            { month: "short", day: "numeric", hour: "2-digit", minute: "2-digit", hour12: false });
    }

    function dollars(cents) {
        if (cents === null || cents === undefined) return "-";
        return (cents < 0 ? "-$" : "$") + page.money(Math.abs(cents));
    }

    // Couriers and restaurants are not shown summaries, and the server refuses couriers anyway
    const showsSummaries = identity.role === "customer" || identity.role === "operator";
    const refundButton = document.getElementById("refund-btn");
    let selectedOrder = null;
    let summaryRequest = 0;
    let historyVersion;
    let historyFresh = false;
    let summaryReady = false;
    let refundPending = false;

    function updateRefundButton() {
        refundButton.hidden = identity.role !== "operator" || selectedOrder?.state !== "delivered"
            || !(selectedOrder.totalCents > 0);
        refundButton.disabled = refundButton.hidden || refundPending || !historyFresh || !summaryReady;
    }

    function clearSummary() {
        ++summaryRequest;
        selectOrder(null);
        summaryReady = false;
        updateRefundButton();
        document.getElementById("summary-section").hidden = true;
        document.getElementById("summary-lines").replaceChildren();
        document.getElementById("summary-refund").hidden = true;
        ["summary-title", "summary-state", "summary-delivered", "summary-subtotal", "summary-delivery",
            "summary-service", "summary-surcharge", "summary-total", "summary-refund-amount"].forEach(function (id) {
            document.getElementById(id).textContent = "";
        });
    }

    function selectOrder(order) {
        selectedOrder = order;
        document.querySelectorAll("#history-rows tr").forEach(function (row) {
            row.classList.toggle("selected", selectedOrder !== null && row.dataset.orderId === String(selectedOrder.orderId));
        });
    }

    refundButton.addEventListener("click", async function () {
        if (refundButton.disabled || refundButton.hidden || refundPending
                || !dashboard.isRefreshCurrent("history", historyVersion)) return;
        const orderId = selectedOrder.orderId;
        refundPending = true;
        historyFresh = false;
        summaryReady = false;
        ++summaryRequest;
        updateRefundButton();
        try {
            await page.command("REFUND_ORDER", "/api/orders/refund", { "order-id": orderId },
                "Refund recorded for order #" + orderId);
            if (historyFresh && dashboard.isRefreshCurrent("history")) page.message("Order #" + orderId + " was refunded.");
        } catch (failure) {
            await dashboard.refresh(["history"]).catch(function () {});
            if (dashboard.isRefreshCurrent("history")) page.error("REFUND_ORDER", failure);
        } finally {
            refundPending = false;
            if (dashboard.isRefreshCurrent("history")) updateRefundButton();
        }
    });

    async function showSummary(order) {
        if (!historyFresh || !dashboard.isRefreshCurrent("history", historyVersion)) return;
        if (order.totalCents === null) {
            clearSummary();
            selectOrder(order);
            return;
        }
        const request = ++summaryRequest;
        selectOrder(order);
        summaryReady = false;
        updateRefundButton();
        document.getElementById("summary-section").hidden = true;
        try {
            const summary = (await window.GitHungryApi.get("/api/history/summary?orderId="
                + encodeURIComponent(order.orderId))).summary;
            if (request !== summaryRequest || !historyFresh
                    || !dashboard.isRefreshCurrent("history", historyVersion)) return;
            if (String(summary.orderId) !== String(selectedOrder.orderId)) throw new Error("The summary does not match the selected order.");
            document.getElementById("summary-title").textContent = "Order #" + summary.orderId + " \u00b7 "
                + summary.restaurantName;
            const badge = document.getElementById("summary-state");
            badge.textContent = order.state.replace("_", " ");
            badge.className = "badge badge-" + order.state;
            document.getElementById("summary-delivered").textContent = when(summary.deliveredAt);
            const lines = document.getElementById("summary-lines");
            lines.replaceChildren();
            summary.lines.forEach(function (line) {
                const row = page.element("div", "summary-row");
                row.append(page.element("span", "", line.quantity + " x " + line.itemName),
                    page.element("span", "", dollars(line.totalCents)));
                lines.appendChild(row);
            });
            document.getElementById("summary-subtotal").textContent = dollars(summary.subtotalCents);
            document.getElementById("summary-delivery").textContent = dollars(summary.deliveryFeeCents);
            document.getElementById("summary-service").textContent = dollars(summary.serviceFeeCents);
            document.getElementById("summary-surcharge").textContent = dollars(summary.surchargeCents);
            document.getElementById("summary-total").textContent = dollars(summary.totalCents);
            document.getElementById("summary-refund").hidden = order.state !== "refunded";
            document.getElementById("summary-refund-amount").textContent = dollars(-summary.totalCents);
            document.getElementById("summary-section").hidden = false;
            summaryReady = true;
            updateRefundButton();
        } catch (failure) {
            if (request === summaryRequest && dashboard.isRefreshCurrent("history", historyVersion)) page.error("SUMMARY", failure);
        }
    }

    function showOrders(orders) {
        const rows = document.getElementById("history-rows");
        rows.replaceChildren();
        orders.forEach(function (order) {
            const row = document.createElement("tr");
            row.dataset.orderId = String(order.orderId);
            // Only billed orders have a summary
            if (showsSummaries) {
                if (order.totalCents !== null) row.classList.add("has-summary");
                row.addEventListener("click", function () { showSummary(order); });
            }
            const state = page.element("td");
            state.appendChild(page.element("span", "badge badge-" + order.state, order.state.replace("_", " ")));
            row.append(page.element("td", "", "#" + order.orderId), page.element("td", "", order.restaurantName),
                state, page.element("td", "", when(order.updatedAt)),
                page.element("td", "col-courier", order.courierName || "-"),
                page.element("td", "amount col-total", dollars(order.totalCents)));
            rows.appendChild(row);
        });
        document.getElementById("history-empty").hidden = orders.length > 0;
    }

    function showLedger(ledger) {
        const rows = document.getElementById("ledger-rows");
        rows.replaceChildren();
        ledger.forEach(function (entry) {
            const row = document.createElement("tr");
            // Hovering a row shows every state change of the order and when it happened
            row.title = entry.times.map(function (time) {
                return time.state.replace("_", " ") + " " + when(time.at);
            }).join("\n");
            const state = page.element("td");
            state.appendChild(page.element("span", "badge badge-" + entry.state, entry.state.replace("_", " ")));
            row.append(page.element("td", "", entry.entryId), page.element("td", "", "#" + entry.orderId),
                page.element("td", "", entry.type), state, page.element("td", "", when(entry.placedAt)),
                page.element("td", "", when(entry.deliveredAt)), page.element("td", "", when(entry.recordedAt)),
                page.element("td", "amount", dollars(entry.subtotalCents)), page.element("td", "amount", dollars(entry.feesCents)),
                page.element("td", entry.type === "refund" ? "amount refund-amount" : "amount", dollars(entry.totalCents)));
            rows.appendChild(row);
        });
        document.getElementById("ledger-empty").hidden = ledger.length > 0;
    }

    async function load(version) {
        if (!dashboard.isRefreshCurrent("history", version)) return;
        historyFresh = false;
        summaryReady = false;
        ++summaryRequest;
        updateRefundButton();
        try {
            const history = await window.GitHungryApi.get("/api/history");
            if (!dashboard.isRefreshCurrent("history", version)) return;
            historyVersion = version;
            historyFresh = true;
            showOrders(history.orders);
            showLedger(history.ledger);
            // Keeps the chosen summary, or shows the most recent delivered order
            const billed = history.orders.filter(function (order) { return order.totalCents !== null; });
            const chosen = history.orders.find(function (order) { return String(order.orderId) === String(selectedOrder?.orderId); })
                || billed[billed.length - 1];
            if (showsSummaries && chosen) {
                await showSummary(chosen);
            } else {
                clearSummary();
            }
        } catch (failure) {
            if (dashboard.isRefreshCurrent("history", version)) throw failure;
        }
    }

    window.GitHungryDashboard.registerRefresh("history", load);
    try { await dashboard.refresh(["history"]); }
    catch (failure) { if (dashboard.isRefreshCurrent("history")) page.error("HISTORY", failure); }
    if (dashboard.isRefreshCurrent("history")) dashboard.startPolling("history", "HISTORY", function () { return !refundPending; });
})();
