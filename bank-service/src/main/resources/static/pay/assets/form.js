// Pomoc pri unosu i provera pre slanja. Poruke su iste kao na serveru, koji uvek ponovo proverava sve podatke
// (ovaj kod moze da se zaobidje, pa nije bezbednosna kontrola, vec samo brza povratna informacija kupcu).
(function () {
  const form = document.getElementById('payment-form');
  if (!form) return;
  const pan = form.elements.pan;
  const holderName = form.elements.holderName;
  const expiry = form.elements.expiry;
  const cvv = form.elements.cvv;

  function luhn(digits) {
    let sum = 0;
    let double = false;
    for (let i = digits.length - 1; i >= 0; i--) {
      let d = digits.charCodeAt(i) - 48;
      if (double) {
        d *= 2;
        if (d > 9) d -= 9;
      }
      sum += d;
      double = !double;
    }
    return sum % 10 === 0;
  }

  // Kao CardBrand.detect na serveru: Visa (4...) ili Mastercard (51-55, 2221-2720)
  function supportedBrand(digits) {
    if (digits.startsWith('4')) return true;
    const p2 = parseInt(digits.slice(0, 2), 10);
    const p4 = parseInt(digits.slice(0, 4), 10);
    return (p2 >= 51 && p2 <= 55) || (p4 >= 2221 && p4 <= 2720);
  }

  const checks = {
    pan: () => {
      const digits = pan.value.replace(/[\s-]/g, '');
      if (!/^\d{12,19}$/.test(digits) || !luhn(digits)) return 'Broj kartice nije ispravan';
      if (!supportedBrand(digits)) return 'Ova vrsta kartice nije podrzana';
      return '';
    },
    holderName: () => holderName.value.trim() === '' ? 'Unesite ime vlasnika kartice' : '',
    expiry: () => {
      const m = /^(0[1-9]|1[0-2])\/(\d{2})$/.exec(expiry.value.trim());
      if (!m) return 'Datum mora biti u formatu MM/YY';
      const now = new Date();
      const expiryMonths = (2000 + parseInt(m[2], 10)) * 12 + parseInt(m[1], 10);
      const currentMonths = now.getUTCFullYear() * 12 + now.getUTCMonth() + 1;
      // Kartica vazi do kraja meseca isteka
      return expiryMonths < currentMonths ? 'Kartica je istekla' : '';
    },
    cvv: () => /^\d{3}$/.test(cvv.value) ? '' : 'Kontrolni broj mora imati 3 cifre'
  };

  function showError(input, message) {
    const field = input.closest('.field');
    let error = field.querySelector('.error');
    if (!error) {
      error = document.createElement('span');
      error.className = 'error';
      error.id = input.id + '-error';
      field.appendChild(error);
    }
    error.textContent = message;
    error.hidden = message === '';
    field.classList.toggle('invalid', message !== '');
    input.setAttribute('aria-invalid', message !== '' ? 'true' : 'false');
    if (message !== '') input.setAttribute('aria-describedby', error.id);
  }

  function validate(input) {
    const message = checks[input.name]();
    showError(input, message);
    return message === '';
  }

  pan.addEventListener('input', () => {
    const digits = pan.value.replace(/\D/g, '').slice(0, 19);
    pan.value = digits.replace(/(.{4})/g, '$1 ').trim();
  });

  expiry.addEventListener('input', () => {
    const digits = expiry.value.replace(/\D/g, '').slice(0, 4);
    expiry.value = digits.length > 2 ? digits.slice(0, 2) + '/' + digits.slice(2) : digits;
  });

  cvv.addEventListener('input', () => {
    cvv.value = cvv.value.replace(/\D/g, '').slice(0, 3);
  });

  // Greska se prikazuje kada kupac napusti polje, a nestaje cim je ispravi
  [pan, holderName, expiry, cvv].forEach((input) => {
    input.addEventListener('blur', () => {
      if (input.value !== '') validate(input);
    });
    input.addEventListener('input', () => {
      if (input.closest('.field').classList.contains('invalid')) validate(input);
    });
  });

  form.addEventListener('submit', (event) => {
    const invalid = [pan, holderName, expiry, cvv].filter((input) => !validate(input));
    if (invalid.length > 0) {
      event.preventDefault();
      invalid[0].focus();
      return;
    }
    // Sprecava dvostruki klik; server svakako dozvoljava samo jedan pokusaj
    form.querySelector('button[type=submit]').disabled = true;
  });
})();
