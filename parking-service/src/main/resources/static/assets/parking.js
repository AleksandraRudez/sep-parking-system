const form = document.querySelector("#startParkingForm");

if (form) {
    const zone = form.querySelector("#zoneCode");
    const duration = form.querySelector("#durationMinutes");
    const estimate = form.querySelector("#priceEstimate");
    const submit = form.querySelector("#submitParking");
    let requestNumber = 0;

    async function updateEstimate() {
        const currentRequest = ++requestNumber;
        const minutes = Number(duration.value);
        const maximum = Number(zone.selectedOptions[0].dataset.maxDuration);
        if (!Number.isInteger(minutes) || minutes < 15 || minutes > maximum) {
            estimate.textContent = `Trajanje mora biti između 15 i ${maximum} minuta za izabranu zonu.`;
            submit.disabled = true;
            return;
        }

        submit.disabled = true;
        estimate.textContent = "Računanje cene...";
        const query = new URLSearchParams({ zoneCode: zone.value, durationMinutes: String(minutes) });
        try {
            const response = await fetch(`/api/parking/quote?${query}`, { headers: { Accept: "application/json" } });
            if (!response.ok) {
                throw new Error("Cena trenutno nije dostupna.");
            }
            const quote = await response.json();
            if (currentRequest === requestNumber) {
                estimate.textContent = `Cena za ${minutes} min: ${quote.amount} ${quote.currency}`;
                submit.disabled = false;
            }
        } catch (error) {
            if (currentRequest === requestNumber) {
                estimate.textContent = error.message;
            }
        }
    }

    zone.addEventListener("change", updateEstimate);
    duration.addEventListener("input", updateEstimate);
    updateEstimate();
}
