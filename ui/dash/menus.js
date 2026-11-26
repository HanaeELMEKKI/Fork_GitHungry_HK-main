(async function () {
    const page = window.GitHungryPage;
    if (!await page.requireSession("customer")) return;
    const restaurantName = new URLSearchParams(window.location.search).get("restaurant-name");
    const form = document.getElementById("order-form");
    const submit = form.querySelector('button[type="submit"]');
    const container = document.getElementById("menu-items");
    let submitting = false;
    let menu;
    let selections = [];

    function updateButton() {
        submit.disabled = submitting || menu.restaurant.status !== "open" || !selections.some(function (selection) {
            return selection.item.status === "available" && selection.quantity > 0;
        });
    }

    form.addEventListener("submit", async function (event) {
        event.preventDefault();
        if (submitting || !menu) return;
        const selected = selections.filter(function (selection) { return selection.item.status === "available" && selection.quantity > 0; });
        if (!selected.length || menu.restaurant.status !== "open") {
            page.error("PLACE_ORDER", new Error("Choose an available item from an open restaurant first."));
            return;
        }
        submitting = true;
        updateButton();
        container.querySelectorAll("button").forEach(function (button) { button.disabled = true; });
        const body = new URLSearchParams({ "restaurant-name": menu.restaurant.name });
        selected.forEach(function (selection) {
            body.append("item-name", selection.item.name);
            body.append("quantity", String(selection.quantity));
        });
        try {
            const result = await page.command("PLACE_ORDER", "/api/orders", body, "Order placed");
            page.message("Order #" + result.orderId + ": " + result.state + (result.eventId ? " - Event ID: " + result.eventId : ""));
            document.getElementById("view-orders").hidden = false;
            selections.forEach(function (selection) { selection.quantity = 0; selection.shown.textContent = "0"; });
        } catch (failure) {
            page.error("PLACE_ORDER", failure);
        } finally {
            submitting = false;
            selections.forEach(function (selection) {
                selection.buttons.forEach(function (button) {
                    button.disabled = selection.item.status !== "available" || menu.restaurant.status !== "open";
                });
            });
            updateButton();
        }
    });

    try {
        if (!restaurantName || !restaurantName.trim()) throw new Error("Select a restaurant from the Restaurants page first.");
        menu = await window.GitHungryApi.get("/api/menus", { "restaurant-name": restaurantName });
        if (!menu.restaurant || !Array.isArray(menu.items)) throw new Error("The server returned an invalid menu.");
        document.getElementById("restaurant-name").textContent = menu.restaurant.name;
        const status = document.getElementById("restaurant-status");
        status.textContent = menu.restaurant.status;
        status.className = "badge badge-" + menu.restaurant.status;
        const band = document.querySelector(".menu-band");
        if (menu.restaurant.name === "Boustan") {
            const logo = page.element("img");
            logo.src = "Images/boustan-logo.png";
            logo.alt = "Boustan logo";
            band.appendChild(logo);
        } else {
            band.classList.add("neutral-cover");
            band.textContent = menu.restaurant.name;
        }
        selections = menu.items.map(function (item) {
            const card = page.element("article", "menu-item" + (item.status === "sold_out" ? " sold-out" : ""));
            const top = page.element("div", "menu-item-top");
            const right = page.element("div", "menu-item-right");
            right.appendChild(page.element("span", "menu-item-price", "$" + page.money(item.priceCents)));
            right.appendChild(page.element("span", "badge" + (item.status === "sold_out" ? " badge-sold-out" : " badge-open"),
                item.status === "sold_out" ? "Sold out" : "Available"));
            const stepper = page.element("div", "stepper");
            const shown = page.element("span", "qty", "0");
            const selection = { item, quantity: 0, shown, buttons: [] };
            [-1, 1].forEach(function (delta) {
                const button = page.element("button", "", delta < 0 ? "-" : "+");
                button.type = "button";
                button.setAttribute("aria-label", (delta < 0 ? "Decrease " : "Increase ") + item.name + " quantity");
                button.disabled = item.status !== "available" || menu.restaurant.status !== "open";
                button.addEventListener("click", function () {
                    if (submitting || button.disabled) return;
                    selection.quantity = Math.max(0, Math.min(2147483647, selection.quantity + delta));
                    shown.textContent = String(selection.quantity);
                    updateButton();
                });
                selection.buttons.push(button);
            });
            stepper.append(selection.buttons[0], shown, selection.buttons[1]);
            right.appendChild(stepper);
            top.append(page.element("span", "menu-item-name", item.name), right);
            card.appendChild(top);
            container.appendChild(card);
            return selection;
        });
        page.message(menu.items.length ? "" : "This restaurant has no menu items yet.");
        updateButton();
    } catch (failure) {
        submit.disabled = true;
        page.error("BROWSE_MENU", failure);
    }
})();
