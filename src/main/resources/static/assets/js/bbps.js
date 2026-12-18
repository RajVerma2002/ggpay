/* ==========================================================
   Live bill lookup (Eko BBPS), used on two pages:
   - Recharge & Bills (public): shows the bill and sends us a payment request
   - Dashboard > Pay a bill (form has data-pay): the retailer pays from the wallet
   ========================================================== */
(function () {
  'use strict';

  const el = (id) => document.getElementById('bbps-' + id);
  const form = el('form');
  if (!form) return;
  const paying = 'pay' in form.dataset;
  const bills = paying ? '/dashboard/bills' : '/api/bbps/bills';

  const category = el('category');
  const biller = el('biller');
  const submit = el('submit');
  const bill = el('bill');
  let current = null;   // the chosen biller: { billerName, fetchBill, fields }
  let inputs = [];      // [{ field, input }] for the biller's own fields
  let amount = null;    // amount input, only for billers that do not send a bill
  let reference = null;
  let shown = null;     // the bill on the screen

  /* ---------- helpers ---------- */
  async function api(path, body) {
    const options = { credentials: 'same-origin', headers: {} };
    if (body) {
      options.method = 'POST';
      options.body = JSON.stringify(body);
      options.headers['Content-Type'] = 'application/json';
      const header = document.querySelector('meta[name="_csrf_header"]');
      if (header) options.headers[header.content] = document.querySelector('meta[name="_csrf"]').content;
    }
    let response;
    try {
      response = await fetch(path, options);
    } catch (e) {
      throw new Error('We could not reach the server. Please check your internet connection.');
    }
    if (response.redirected) { // logged out meanwhile
      location.reload();
      throw new Error('Please log in again.');
    }
    const data = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(data.error || 'Something went wrong. Please refresh the page and try again.');
    return data;
  }

  function problem(id, message) {
    el(id).textContent = message || '';
    el(id).hidden = !message;
  }

  function fill(select, items, first) {
    select.replaceChildren(new Option(first, ''), ...items.map((i) => new Option(i.label, i.value)));
  }

  function mark(input, message) {
    const holder = input.closest('.aio-field');
    holder.querySelectorAll('.aio-error').forEach((e) => e.remove());
    input.classList.toggle('aio-invalid', !!message);
    if (message) {
      const error = document.createElement('span');
      error.className = 'aio-error';
      error.textContent = message;
      holder.append(error);
    }
    return !message;
  }

  function addField(label, input) {
    const column = document.createElement('div');
    column.className = 'col-md-6';
    const holder = document.createElement('label');
    holder.className = 'aio-field';
    const title = document.createElement('span');
    title.className = 'aio-field__label';
    title.textContent = label;
    holder.append(title, input);
    column.append(holder);
    el('fields').append(column);
    return input;
  }

  function textInput(placeholder, mode) {
    const input = document.createElement('input');
    input.className = 'aio-input';
    input.type = 'text';
    input.maxLength = 100;
    input.placeholder = placeholder;
    if (mode) input.inputMode = mode;
    return input;
  }

  function matches(regex, value) {
    try { return new RegExp('^(?:' + regex + ')$').test(value); } catch (e) { return true; } // the server checks again
  }

  function clearBiller() {
    current = null;
    inputs = [];
    amount = null;
    el('fields').replaceChildren();
    submit.disabled = true;
    problem('problem');
  }

  /* ---------- choose bill type, then biller ---------- */
  async function loadCategories() {
    try {
      const list = await api('/api/bbps/categories');
      fill(category, list.map((c) => ({ label: c.name, value: c.id })), 'Select');
      const wanted = new URLSearchParams(location.search).get('category');
      if (list.some((c) => String(c.id) === wanted)) {
        category.value = wanted;
        category.dispatchEvent(new Event('change'));
      }
    } catch (e) {
      fill(category, [], 'Not available');
      problem('problem', e.message);
    }
  }

  category.addEventListener('change', async () => {
    clearBiller();
    mark(category);
    const chosen = category.value;
    biller.disabled = true;
    fill(biller, [], chosen ? 'Loading...' : 'Select bill type first');
    if (!chosen) return;
    try {
      const list = await api('/api/bbps/billers?category=' + chosen);
      if (category.value !== chosen) return; // changed while loading
      fill(biller, list.map((b) => ({ label: b.name, value: b.id })), list.length ? 'Select' : 'No billers found');
      biller.disabled = !list.length;
    } catch (e) {
      if (category.value !== chosen) return;
      fill(biller, [], 'Not available');
      problem('problem', e.message);
    }
  });

  biller.addEventListener('change', async () => {
    clearBiller();
    mark(biller);
    const chosen = biller.value;
    if (!chosen) return;
    try {
      const data = await api('/api/bbps/billers/' + chosen + '?category=' + category.value);
      if (biller.value !== chosen) return;
      current = data;
      inputs = data.fields.map((field) => {
        let input;
        if (field.options.length) {
          input = document.createElement('select');
          input.className = 'aio-input aio-select';
          fill(input, field.options, 'Select');
        } else {
          input = textInput('Enter ' + field.label);
        }
        return { field, input: addField(field.label, input) };
      });
      if (!data.fetchBill) amount = addField('Amount (₹)', textInput('Enter amount', 'decimal'));
      el('submit-text').textContent = data.fetchBill ? (paying ? 'Get bill' : 'Get Bill') : 'Continue';
      submit.disabled = false;
    } catch (e) {
      if (biller.value === chosen) problem('problem', e.message);
    }
  });

  /* ---------- get the bill ---------- */
  function valid() {
    const value = (input) => input.value.trim();
    const checks = inputs.map(({ field, input }) => mark(input,
      !value(input) ? 'This field is required.'
        : (!field.options.length && field.regex && !matches(field.regex, value(input)) ? field.error : '')));
    if (amount) checks.push(mark(amount, /^\d+(\.\d{1,2})?$/.test(value(amount)) && +value(amount) >= 1 ? '' : 'Please enter a valid amount.'));
    checks.push(mark(el('name'), /^[A-Za-z][A-Za-z ]{1,59}$/.test(value(el('name'))) ? '' : 'Please enter the name using letters only.'));
    checks.push(mark(el('mobile'), /^[6-9]\d{9}$/.test(value(el('mobile'))) ? '' : 'Enter a valid 10-digit mobile number.'));
    return checks.every(Boolean);
  }

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    e.stopPropagation(); // allinone.js would send this as a normal request form
    problem('problem');
    if (!current) return;
    if (!valid()) {
      form.querySelector('.aio-invalid').focus();
      return;
    }
    const label = el('submit-text').textContent;
    submit.disabled = true;
    el('submit-text').textContent = 'Please wait...';
    try {
      showBill(await api(bills, {
        category: +category.value,
        billerId: +biller.value,
        name: el('name').value.trim(),
        mobile: el('mobile').value.trim(),
        amount: amount ? amount.value.trim() : null,
        fields: Object.fromEntries(inputs.map(({ field, input }) => [field.name, input.value.trim()])),
      }));
    } catch (error) {
      problem('problem', error.message);
    } finally {
      submit.disabled = false;
      el('submit-text').textContent = label;
    }
  });

  /* ---------- show the bill, then ask for payment ---------- */
  function rows(pairs) {
    el('bill-rows').replaceChildren(...pairs.filter(([, value]) => value).flatMap(([name, value]) => {
      const dt = document.createElement('dt');
      const dd = document.createElement('dd');
      dt.textContent = name;
      dd.textContent = value;
      return [dt, dd];
    }));
  }

  const inr = (value) => Number(value).toLocaleString('en-IN', { style: 'currency', currency: 'INR' });

  function showBill(data) {
    shown = data;
    reference = data.reference;
    const total = inr(data.amount);
    bill.removeAttribute('data-state');
    el('bill-title').textContent = paying ? 'Confirm the bill' : 'Your Bill';
    rows([['Biller', data.billerName], [inputs[0].field.label, inputs[0].input.value.trim()],
      ['Name on bill', data.nameOnBill], ['Due date', data.dueDate], ['Amount', total]]);
    el('bill-note').textContent = paying ? 'Collect ' + total + ' from the customer, then press Pay.'
      : 'Please check the details. No money is taken now.';
    if (paying) {
      el('confirm').textContent = 'Pay ' + total;
      el('receipt').hidden = true;
    }
    problem('bill-problem');
    el('confirm').hidden = false;
    el('back').hidden = false;
    el('back').textContent = 'Change details';
    form.hidden = true;
    bill.hidden = false;
    bill.focus();
  }

  /* ---------- retailer: pay from the wallet ---------- */
  const results = {
    SUCCESS: ['Bill paid', 'The bill is paid. You can print the receipt for the customer.'],
    FAILED: ['Payment failed', 'The bill is not paid. The amount is back in your wallet.'],
  };

  async function payBill() {
    const result = await api(bills + '/' + reference + '/pay', { amount: shown.amount });
    document.getElementById('balance').textContent = inr(result.balance);
    if (result.status === 'DRAFT') { // nothing was paid: low balance, or the bill changed
      showBill({ ...shown, amount: result.amount });
      problem('bill-problem', result.message);
      return;
    }
    const [title, note] = results[result.status] || ['Waiting for the result',
      'The bill may already be paid. Do not pay it again. Open the receipt and use Check status.'];
    bill.dataset.state = results[result.status] ? result.status : 'PENDING';
    el('bill-title').textContent = title;
    el('bill-note').textContent = result.status === 'FAILED' ? note + ' Reason: ' + result.message : note;
    el('receipt').href = '/dashboard/payments/' + reference;
    el('receipt').textContent = result.status === 'SUCCESS' ? 'Open receipt' : 'Open payment';
    el('receipt').hidden = false;
    finish();
  }

  function finish() {
    el('confirm').hidden = true;
    el('back').hidden = false;
    el('back').textContent = 'Pay another bill';
    bill.focus();
  }

  el('confirm').addEventListener('click', async () => {
    problem('bill-problem');
    el('confirm').disabled = true;
    try {
      if (paying) {
        el('back').hidden = true; // no way back while the payment is running
        el('confirm').textContent = 'Paying, please wait...';
        await payBill();
        return;
      }
      await api(bills + '/' + reference + '/confirm', {});
      el('bill-title').textContent = 'Request Received';
      el('bill-note').textContent = 'Reference No: ' + reference + '. Your bill is not paid yet. '
        + 'Our team will contact you on your mobile to collect the payment, then pay the bill.';
      finish();
    } catch (e) {
      problem('bill-problem', e.message);
      if (paying) { // the answer got lost on the way: paying again could pay twice
        el('bill-note').textContent = 'Before you try again, look in Transactions whether this bill was paid.';
        el('confirm').hidden = true;
        el('back').hidden = false;
        el('back').textContent = 'Start again';
      }
    } finally {
      el('confirm').disabled = false;
    }
  });

  el('back').addEventListener('click', () => {
    if (el('confirm').hidden) { // finished: start again with empty biller fields
      inputs.forEach(({ input }) => { input.value = ''; });
      if (paying) { el('name').value = ''; el('mobile').value = ''; } // the next customer
      if (amount) amount.value = '';
    }
    bill.hidden = true;
    form.hidden = false;
  });

  loadCategories();
})();
