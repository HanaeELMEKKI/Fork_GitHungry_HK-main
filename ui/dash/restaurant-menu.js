(async function () {
    const page = window.GitHungryPage;
    const identity = await page.requireSession("restaurant");
    if (!identity) return;
    const form = document.getElementById("menu-form");
    const add = document.getElementById("add-item-form");
    const container = document.getElementById("menu-rows");
    const fields = document.getElementById("add-fields");
    const save = form.querySelector('button[type="submit"]');
    let busy = false;
    let rows = [];
    document.getElementById("menu-heading").textContent = identity.restaurantName + " menu";

    // Parse decimal dollars as strings: 12.99 becomes 12 * 100 + 99 exactly.
    function cents(value) {
        if (!/^\d+(?:\.\d{1,2})?$/.test(value)) throw new Error("Enter a nonnegative price with at most two decimal places.");
        const parts = value.split(".");
        const amount = Number(parts[0]) * 100 + Number((parts[1] || "").padEnd(2, "0"));
        if (!Number.isSafeInteger(amount) || amount > 2147483647) throw new Error("The price is too large.");
        return amount;
    }

    async function load() {
        const result = await window.GitHungryApi.get("/api/menus", { "restaurant-name": identity.restaurantName });
        if (!Array.isArray(result.items)) throw new Error("The server returned an invalid menu.");
        const nextRows = result.items.map(function (item) {
            const node = page.element("div", "menu-edit-row");
            const name = page.element("input");
            name.type = "text";
            name.value = item.name;
            name.required = true;
            name.setAttribute("aria-label", "Name for " + item.name);
            const price = page.element("input");
            price.type = "number";
            price.min = "0";
            price.step = "0.01";
            price.value = page.money(item.priceCents);
            price.required = true;
            price.setAttribute("aria-label", "Price for " + item.name);
            const status = page.element("select");
            status.setAttribute("aria-label", "Availability for " + item.name);
            for (const value of ["available", "sold_out"]) {
                const option = page.element("option", "", value === "available" ? "Available" : "Sold out");
                option.value = value;
                status.appendChild(option);
            }
            status.value = item.status;
            node.append(name, price, status);
            return { item, node, name, price, status };
        });
        container.replaceChildren(...nextRows.map(function (row) { return row.node; }));
        rows = nextRows;
        save.disabled = rows.length === 0;
        fields.disabled = false;
        document.getElementById("empty-menu").hidden = rows.length !== 0;
    }

    async function submit(event, adding) {
        event.preventDefault();
        if (busy) return;
        busy = true;
        save.disabled = true;
        fields.disabled = true;
        container.querySelectorAll("input, select").forEach(function (node) { node.disabled = true; });
        let completed = 0;
        try {
            if (adding) {
                await page.command("ADD_MENU_ITEM", "/api/menus/add", {
                    "restaurant-name": identity.restaurantName,
                    name: document.getElementById("new-name").value,
                    "price-cents": cents(document.getElementById("new-price").value)
                }, "Menu item added");
                add.reset();
                completed++;
            } else {
                // Validate every draft before sending any updates. The existing API saves one item at a time.
                const changes = rows.map(function (row) {
                    return { row, name: row.name.value, price: cents(row.price.value), status: row.status.value };
                }).filter(function (change) {
                    return change.name !== change.row.item.name || change.price !== change.row.item.priceCents
                        || change.status !== change.row.item.status;
                });
                if (!changes.length) { page.message("No menu changes to save."); return; }
                for (const change of changes) {
                    const statusOnly = change.name === change.row.item.name && change.price === change.row.item.priceCents;
                    const parameters = { "restaurant-name": identity.restaurantName, "item-id": change.row.item.id, status: change.status };
                    if (!statusOnly) { parameters.name = change.name; parameters["price-cents"] = change.price; }
                    await page.command("MANAGE_MENU", statusOnly ? "/api/menus/status" : "/api/menus/update", parameters, "Menu item saved");
                    // Keep each confirmed snapshot if a later item fails; unsaved drafts stay editable.
                    change.row.item = { ...change.row.item, name: change.name, priceCents: change.price, status: change.status };
                    completed++;
                }
            }
            page.message(adding ? "Menu item added." : "Menu changes saved.");
            await load();
        } catch (failure) {
            if (completed) failure.message = completed + " item(s) saved. " + failure.message;
            page.error(adding ? "ADD_MENU_ITEM" : "MANAGE_MENU", failure);
        } finally {
            busy = false;
            save.disabled = rows.length === 0;
            fields.disabled = false;
            container.querySelectorAll("input, select").forEach(function (node) { node.disabled = false; });
        }
    }

    form.addEventListener("submit", function (event) { return submit(event, false); });
    add.addEventListener("submit", function (event) { return submit(event, true); });
    try {
        await load();
        page.message("");
    } catch (failure) {
        page.error("VIEW_RESTAURANT_MENU", failure);
    }
})();
