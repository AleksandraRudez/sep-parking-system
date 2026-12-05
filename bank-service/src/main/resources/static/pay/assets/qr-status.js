(() => {
  const script = document.currentScript;
  const statusUrl = script?.dataset.statusUrl;
  const statusText = document.getElementById("qr-status-text");

  if (!statusUrl) {
    return;
  }

  const poll = async () => {
    try {
      const response = await fetch(statusUrl, { headers: { Accept: "application/json" } });
      if (!response.ok) {
        throw new Error("Status placanja nije dostupan.");
      }
      const result = await response.json();
      if (result.returnUrl) {
        window.location.assign(result.returnUrl);
        return;
      }
      if (statusText) {
        statusText.textContent = result.status === "PROCESSING"
          ? "Banka obrađuje plaćanje..."
          : "Čekamo potvrdu plaćanja...";
      }
      window.setTimeout(poll, 1500);
    } catch (error) {
      if (statusText) {
        statusText.textContent = "Veza je privremeno prekinuta. Pokušavamo ponovo...";
      }
      console.error(error);
      window.setTimeout(poll, 5000);
    }
  };

  window.setTimeout(poll, 1500);
})();
