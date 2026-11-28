/* ==========================================================
   All-in-One Services - site interactions
   Forms are posted to the Spring Boot backend (POST /api/requests).
   ========================================================== */
(function ($) {
  'use strict';

  /* ---------- helpers ---------- */
  const inr = (n) => Math.round(n).toLocaleString('en-IN');
  const scrollToEl = (el) => {
    if (!el) return;
    const top = el.getBoundingClientRect().top + window.pageYOffset - 130;
    window.scrollTo({ top, behavior: 'smooth' });
  };
  const refreshPicker = (sel) => {
    if ($.fn.selectpicker && $(sel).hasClass('selectpicker')) $(sel).selectpicker('refresh');
  };

  /* ---------- modal ---------- */
  const modal = $(`
    <div class="aio-modal" role="dialog" aria-modal="true" aria-labelledby="aio-modal-title">
      <div class="aio-modal__box">
        <button type="button" class="aio-modal__close" aria-label="Close"><i class="fas fa-times"></i></button>
        <span class="aio-modal__icon"><i class="fas fa-check"></i></span>
        <h3 class="aio-modal__title" id="aio-modal-title">Request Received!</h3>
        <p class="aio-modal__text"></p>
        <div class="aio-modal__ref"></div><br>
        <button type="button" class="insuba-btn insuba-btn--base aio-modal__ok"><span>Done</span></button>
      </div>
    </div>`).appendTo('body');

  function openModal(text, ref, title) {
    modal.find('.aio-modal__title').text(title || 'Request Received!');
    modal.find('.aio-modal__text').text(text);
    modal.find('.aio-modal__ref').text(ref ? 'Reference No: ' + ref : '').toggle(!!ref);
    modal.addClass('open');
    modal.find('.aio-modal__ok').trigger('focus');
  }
  function closeModal() { modal.removeClass('open'); }
  modal.on('click', function (e) {
    if (e.target === this || $(e.target).closest('.aio-modal__close, .aio-modal__ok').length) closeModal();
  });
  $(document).on('keydown', (e) => { if (e.key === 'Escape') closeModal(); });

  /* ---------- validation ---------- */
  function fieldMessage(el) {
    const v = el.validity;
    if (v.valueMissing) return el.type === 'checkbox' ? 'Please accept to continue.' : 'This field is required.';
    if (v.patternMismatch) return el.title || 'Please enter a valid value.';
    if (v.typeMismatch && el.type === 'email') return 'Please enter a valid email address.';
    if (v.rangeUnderflow) return 'Minimum value is ' + el.min + '.';
    if (v.tooShort) return 'Please enter at least ' + el.minLength + ' characters.';
    return 'Please check this field.';
  }

  function markField(el, ok) {
    const $el = $(el);
    const target = $el.hasClass('selectpicker') ? $el.closest('.bootstrap-select') : $el;
    target.toggleClass('aio-invalid', !ok);
    const holder = $el.closest('.aio-field, .contact__form__control, .login-page__form-input-box, .login-page__checked-box');
    holder.find('.aio-error').remove();
    if (!ok && holder.length && !$el.closest('.aio-form--inline').length) {
      holder.append('<span class="aio-error">' + fieldMessage(el) + '</span>');
    }
  }

  function validateForm(form) {
    let firstBad = null;
    $(form).find('input, select, textarea').each(function () {
      if (this.type === 'hidden' || this.disabled || $(this).closest('.is-hidden').length) return;
      if (this.closest('.bootstrap-select') && this.tagName !== 'SELECT') return; // bootstrap-select search box
      const ok = this.checkValidity();
      markField(this, ok);
      if (!ok && !firstBad) firstBad = this;
    });
    if (firstBad) {
      const visible = $(firstBad).is(':visible') ? firstBad : $(firstBad).closest('.bootstrap-select')[0];
      if (visible) { scrollToEl(visible); if (visible.focus) visible.focus({ preventScroll: true }); }
      if ($(form).closest('.aio-form--inline').length && firstBad.reportValidity) firstBad.reportValidity();
    }
    return !firstBad;
  }

  $(document).on('input change', '.aio-form input, .aio-form select, .aio-form textarea', function () {
    if ($(this).hasClass('aio-invalid') || $(this).closest('.bootstrap-select').hasClass('aio-invalid')) {
      markField(this, this.checkValidity());
    }
  });

  $(document).on('submit', '.aio-form', function (e) {
    e.preventDefault();
    const form = this;
    if (form.id === 'food-order' && !Cart.count()) {
      openModal('Your cart is empty. Please add at least one item to place an order.', '', 'Cart is Empty');
      return;
    }
    if (!validateForm(form)) return;

    let msg = $(form).data('success') || 'Thank you! We will contact you shortly.';
    const data = new FormData(form);
    data.append('_form', form.id || $(form).data('form') || 'form');
    data.append('_page', location.pathname);
    if (form.id === 'food-order') {
      data.append('items', Object.values(Cart.items).map((it) => it.name + ' x' + it.qty).join(', '));
      data.append('total', String(Cart.total()));
      msg += ' Order total: ₹' + inr(Cart.total()) + '.';
    }

    const headers = {};
    const token = $('meta[name="_csrf"]').attr('content');
    if (token) headers[$('meta[name="_csrf_header"]').attr('content')] = token;
    const btn = $(form).find('[type=submit]').prop('disabled', true);

    fetch('/api/requests', { method: 'POST', body: data, headers, credentials: 'same-origin' })
      .then((r) => r.json().then((j) => ({ ok: r.ok, j })))
      .then(({ ok, j }) => {
        if (!ok) { openModal(j.error || 'Please check the details and try again.', '', 'Could not submit'); return; }
        if (form.id === 'food-order') Cart.clear();
        openModal(msg, j.reference);
        form.reset();
        $(form).find('select').each(function () { refreshPicker(this); });
        $(form).find('.aio-plan').removeClass('selected');
        $(form).find('[data-trip-toggle] input:checked').trigger('change');
      })
      .catch(() => openModal('We could not reach the server. Please check your internet connection or call us.', '', 'Network error'))
      .finally(() => btn.prop('disabled', false));
  });

  /* ---------- tabs ---------- */
  function activateTab(key, scroll) {
    const btn = $('.aio-tabs__btn[data-aio-tab="' + key + '"]');
    if (!btn.length) return false;
    const tabs = btn.closest('.aio-tabs');
    tabs.find('.aio-tabs__btn').removeClass('active');
    btn.addClass('active');
    tabs.find('.aio-tabs__pane').removeClass('active');
    tabs.find('.aio-tabs__pane[data-pane="' + key + '"]').addClass('active');
    if (scroll) scrollToEl(tabs.closest('.aio-action-card')[0] || tabs[0]);
    return true;
  }
  $(document).on('click', '.aio-tabs__btn', function () { activateTab($(this).data('aio-tab'), false); });

  // links like href="#dth" or "page.html#dth" on the same page
  $(document).on('click', 'a[href*="#"]', function (e) {
    const url = new URL(this.href, location.href);
    if (url.pathname !== location.pathname || !url.hash || $(this).is('[data-aio-pick]')) return;
    if (activateTab(url.hash.slice(1), true)) {
      e.preventDefault();
      history.replaceState(null, '', url.hash);
      $('.mobile-nav__wrapper').removeClass('expanded');
      $('body').removeClass('locked');
    }
  });

  function handleHash() {
    const key = location.hash.slice(1);
    if (!key) return;
    if (!activateTab(key, true)) {
      const el = document.getElementById(key);
      if (el) scrollToEl(el);
    }
  }
  $(window).on('load', () => setTimeout(handleHash, 400));
  $(window).on('hashchange', handleHash);

  /* ---------- "Apply now" links preselect a service in the form ---------- */
  $(document).on('click', '[data-aio-pick]', function (e) {
    e.preventDefault();
    const form = document.getElementById($(this).data('aio-pick'));
    if (!form) return;
    const field = form.querySelector('[name="' + $(this).data('field') + '"]');
    const value = String($(this).data('value'));
    if (field) {
      const opt = Array.from(field.options || []).find((o) => o.value === value || o.text === value);
      if (opt) { field.value = opt.value; refreshPicker(field); markField(field, true); }
    }
    const pane = $(form).closest('.aio-tabs__pane');
    if (pane.length) activateTab(pane.data('pane'), false);
    scrollToEl($(form).closest('.aio-action-card')[0] || form);
    const next = $(form).find('input:not([type=radio]):not([type=hidden])').filter(function () { return !this.value; }).first();
    setTimeout(() => next.trigger('focus'), 600);
  });

  /* ---------- recharge plans ---------- */
  $(document).on('click', '.aio-plan', function () {
    const form = $(this).closest('form');
    form.find('.aio-plan').removeClass('selected');
    $(this).addClass('selected');
    const amount = form.find('[data-plan-target]');
    amount.val($(this).data('amount'));
    markField(amount[0], true);
  });

  /* ---------- flight round trip toggle ---------- */
  $(document).on('change', '[data-trip-toggle] input', function () {
    const form = $(this).closest('form');
    const round = form.find('[data-trip-toggle] input:checked').val() === 'Round Trip';
    form.find('.aio-return-field').toggleClass('is-hidden', !round).find('input').prop('required', round);
  });
  $('[data-trip-toggle] input:checked').trigger('change');

  /* ---------- dates: no past dates, checkout after checkin ---------- */
  const today = new Date();
  const iso = (d) => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
  $('input[data-min-today]').attr('min', iso(today));
  $('input[name="dob"]').attr('max', iso(today));
  $(document).on('change', 'input[name="depart"], input[name="checkin"]', function () {
    const pair = $(this).closest('form').find(this.name === 'depart' ? 'input[name="return"]' : 'input[name="checkout"]');
    pair.attr('min', this.value);
    if (pair.val() && pair.val() < this.value) pair.val('');
  });

  /* ---------- EMI calculator ---------- */
  $('[data-emi]').each(function () {
    const box = $(this);
    const calc = () => {
      const P = +box.find('[data-in="amount"]').val();
      const rate = +box.find('[data-in="rate"]').val();
      const n = +box.find('[data-in="tenure"]').val();
      const r = rate / 12 / 100;
      const emi = r ? (P * r * Math.pow(1 + r, n)) / (Math.pow(1 + r, n) - 1) : P / n;
      box.find('[data-out="amount"]').text(inr(P));
      box.find('[data-out="rate"]').text(rate);
      box.find('[data-out="tenure"]').text(n);
      box.find('[data-out="emi"]').text(inr(emi));
      box.find('[data-out="interest"]').text(inr(emi * n - P));
      box.find('[data-out="total"]').text(inr(emi * n));
    };
    box.on('input', 'input[type=range]', calc);
    calc();
  });

  /* ---------- partner income calculator ---------- */
  $('[data-calc]').each(function () {
    const box = $(this);
    const calc = () => {
      let total = 0;
      box.find('[data-calc-row]').each(function () {
        const row = $(this);
        const vol = +row.find('[data-calc-vol]').val();
        const comm = Math.max(0, +row.find('[data-calc-comm]').val() || 0);
        row.find('[data-calc-count]').text(vol);
        total += vol * comm * (+row.data('per'));
      });
      $('[data-calc-total]').text(inr(total));
    };
    box.on('input', 'input', calc);
    calc();
  });

  /* ---------- food: filter ---------- */
  $(document).on('click', '.aio-food-filter', function () {
    $('.aio-food-filter').removeClass('active');
    $(this).addClass('active');
    const cat = $(this).data('cat');
    $('.aio-food-col').each(function () {
      $(this).toggleClass('is-hidden', cat !== '*' && $(this).data('cat') !== cat);
    });
  });

  /* ---------- food: cart ---------- */
  const Cart = {
    key: 'aio_cart',
    items: {},
    load() { try { this.items = JSON.parse(localStorage.getItem(this.key)) || {}; } catch (e) { this.items = {}; } },
    save() { try { localStorage.setItem(this.key, JSON.stringify(this.items)); } catch (e) { /* ignore */ } this.render(); },
    add(id, name, price) { const it = this.items[id] || { name, price, qty: 0 }; it.qty += 1; this.items[id] = it; this.save(); },
    change(id, d) { if (!this.items[id]) return; this.items[id].qty += d; if (this.items[id].qty <= 0) delete this.items[id]; this.save(); },
    clear() { this.items = {}; this.save(); },
    count() { return Object.values(this.items).reduce((a, b) => a + b.qty, 0); },
    sub() { return Object.values(this.items).reduce((a, b) => a + b.qty * b.price, 0); },
    delivery() { const s = this.sub(); return s === 0 || s >= 499 ? 0 : 30; },
    total() { return this.sub() + this.delivery(); },
    render() {
      const wrap = $('[data-cart-items]');
      if (!wrap.length) return;
      const ids = Object.keys(this.items);
      if (!ids.length) {
        wrap.html('<p class="aio-cart__empty">Your cart is empty. Add some tasty items!</p>');
      } else {
        wrap.html(ids.map((id) => {
          const it = this.items[id];
          const name = $('<div>').text(it.name).html();
          return `<div class="aio-cart__item"><span class="aio-cart__item-name">${name}</span>
            <span class="aio-cart__qty"><button type="button" data-cart-dec="${id}" aria-label="Decrease">-</button><span>${it.qty}</span><button type="button" data-cart-inc="${id}" aria-label="Increase">+</button></span>
            <span class="aio-cart__item-price">₹${inr(it.qty * it.price)}</span></div>`;
        }).join(''));
      }
      $('[data-cart-sub]').text(inr(this.sub()));
      const d = this.delivery();
      $('[data-cart-delivery]').html(d ? '₹' + d : (this.sub() ? '<b style="color:#2f9e44">FREE</b>' : '₹0'));
      $('[data-cart-total]').text(inr(this.total()));
      $('.aio-food-add').each(function () {
        const it = Cart.items[$(this).data('id')];
        $(this).toggleClass('added', !!it).html(it ? '<i class="fas fa-check"></i> ' + it.qty + ' added' : '<i class="fas fa-plus"></i> Add');
      });
    },
  };
  Cart.load();
  Cart.render();
  $(document).on('click', '.aio-food-add', function () { Cart.add($(this).data('id'), $(this).data('name'), +$(this).data('price')); });
  $(document).on('click', '[data-cart-inc]', function () { Cart.change($(this).data('cart-inc'), 1); });
  $(document).on('click', '[data-cart-dec]', function () { Cart.change($(this).data('cart-dec'), -1); });

  /* ---------- service search ---------- */
  const SEARCH = [
    [['upi cash', 'upi withdrawal'], '/banking-services#upi-cash-withdrawal'],
    [['micro atm', 'matm'], '/banking-services#micro-atm-withdrawal'],
    [['emi collection', 'cms', 'lic', 'premium', 'collection'], '/mobile-recharge#emi'],
    [['courier', 'parcel'], '/travel-booking#courier'],
    [['gold', 'gift', 'solar', 'ott', 'broadband connection'], '/other-services'],
    [['retailer', 'distributor', 'white label', 'whitelabel', 'api', 'commission', 'income'], '/partner'],
    [['device', 'biometric', 'scanner', 'printer', 'soundbox', 'pos', 'machine'], '/devices'],
    [['recharge', 'mobile', 'prepaid', 'postpaid', 'jio', 'airtel', 'vi', 'bsnl', 'plan'], '/mobile-recharge#mobile'],
    [['dth', 'tata play', 'dish', 'd2h', 'tv'], '/mobile-recharge#dth'],
    [['electricity', 'bill', 'gas', 'water', 'lpg', 'broadband', 'light'], '/mobile-recharge#electricity'],
    [['fastag', 'toll'], '/mobile-recharge#fastag'],
    [['aadhaar', 'aadhar', 'uidai', 'pvc', 'address', 'biometric'], '/aadhaar-services'],
    [['pan', 'e-pan', 'epan', 'income tax'], '/pan-card-services'],
    [['kyc', 'ckyc', 're-kyc', 'demat', 'mutual'], '/kyc-services'],
    [['insurance', 'policy', 'health', 'life', 'term', 'car', 'bike', 'motor'], '/insurance'],
    [['flight', 'air', 'plane', 'ticket'], '/travel-booking#flight'],
    [['train', 'irctc', 'tatkal', 'railway', 'pnr'], '/travel-booking#train'],
    [['bus'], '/travel-booking#bus'],
    [['hotel', 'room', 'stay'], '/travel-booking#hotel'],
    [['travel', 'holiday', 'passport', 'visa', 'tour'], '/travel-booking'],
    [['food', 'order', 'pizza', 'biryani', 'meal', 'dosa', 'burger'], '/food-order'],
    [['bank', 'aeps', 'money', 'transfer', 'account', 'atm', 'cash', 'withdraw'], '/banking-services'],
    [['loan', 'emi', 'credit card'], '/banking-services#emi'],
    [['contact', 'help', 'support', 'call'], '/contact'],
    [['partner', 'retailer', 'franchise'], '/#partner'],
  ];
  $(document).on('submit', '.aio-search', function (e) {
    e.preventDefault();
    const q = $(this).find('input').val().toLowerCase().trim();
    if (!q) return;
    const hit = SEARCH.find(([keys]) => keys.some((k) => q.includes(k) || k.includes(q)));
    location.href = hit ? hit[1] : '/services';
  });
})(jQuery);
