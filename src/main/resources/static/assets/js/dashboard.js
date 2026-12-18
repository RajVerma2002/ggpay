/* Menu, confirm box and small helpers for the partner dashboard. */
(function () {
  'use strict';

  const root = document.documentElement;
  const byId = (id) => document.getElementById(id);

  /* ---------- side menu: small on wide screens, slides in on small screens ---------- */
  const toggle = byId('menu-toggle');
  const narrow = matchMedia('(max-width: 1000px)');
  const sync = () => toggle.setAttribute('aria-expanded',
    String(narrow.matches ? root.classList.contains('menu-open') : !root.classList.contains('menu-small')));
  const close = () => {
    if (!root.classList.contains('menu-open')) return;
    root.classList.remove('menu-open');
    toggle.focus();
    sync();
  };

  toggle.addEventListener('click', () => {
    if (narrow.matches) {
      root.classList.add('menu-open');
      byId('menu').querySelector('.menu__item').focus();
    } else {
      const small = root.classList.toggle('menu-small');
      try { localStorage.setItem('ggpay-menu', small ? 'small' : 'full'); } catch (e) { /* private mode */ }
    }
    sync();
  });
  byId('menu-shade').addEventListener('click', close);
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') close(); });
  narrow.addEventListener('change', () => { root.classList.remove('menu-open'); sync(); });
  sync();

  /* ---------- forms: ask first when needed (data-ask), and send only once ---------- */
  const ask = byId('ask');
  let confirmed = null;
  document.addEventListener('submit', (e) => {
    const form = e.target;
    if (form.method !== 'post' || e.defaultPrevented) return;
    const button = e.submitter;
    const question = button && button.dataset.ask;
    if (question && confirmed !== form) {
      e.preventDefault();
      const amount = form.elements.amount;
      byId('ask-text').textContent = question.replace('{amount}',
        amount ? Number(amount.value).toLocaleString('en-IN', { style: 'currency', currency: 'INR' }) : '');
      byId('ask-yes').textContent = button.textContent.trim();
      byId('ask-yes').onclick = () => {
        confirmed = form;
        ask.close();
        form.requestSubmit(button);
      };
      ask.showModal();
      return;
    }
    confirmed = null;
    // After the browser has read the form, so the pressed button's value is still sent
    setTimeout(() => form.querySelectorAll('button').forEach((b) => { b.disabled = true; }));
  });
  byId('ask-no').addEventListener('click', () => ask.close());
  window.addEventListener('pageshow', (e) => {
    if (e.persisted) location.reload(); // "Back" must not show an old balance or an old form
  });

  /* ---------- copy the login details of a new member, print a receipt ---------- */
  document.querySelectorAll('[data-copy]').forEach((button) => {
    button.addEventListener('click', async () => {
      try {
        await navigator.clipboard.writeText(button.dataset.copy);
        button.textContent = 'Copied';
      } catch (e) {
        button.textContent = 'Please copy by hand';
      }
    });
  });
  document.querySelectorAll('[data-print]').forEach((b) => b.addEventListener('click', () => window.print()));

  /* ---------- retailer home: bill types ---------- */
  const services = byId('services');
  if (services) {
    const icons = [['Electricity', 'fa-bolt'], ['Gas', 'fa-fire'], ['LPG', 'fa-fire-alt'], ['Water', 'fa-tint'],
      ['DTH', 'fa-satellite-dish'], ['Cable', 'fa-tv'], ['Broadband', 'fa-wifi'], ['Landline', 'fa-phone-alt'],
      ['Mobile', 'fa-mobile-alt'], ['FASTag', 'fa-road'], ['Insurance', 'fa-umbrella'], ['Loan', 'fa-landmark'],
      ['Credit Card', 'fa-credit-card'], ['Education', 'fa-graduation-cap'], ['Hospital', 'fa-hospital'],
      ['Housing', 'fa-building'], ['Munic', 'fa-city'], ['Tax', 'fa-percent'], ['Rental', 'fa-home'],
      ['Clubs', 'fa-users'], ['EV', 'fa-charging-station']];
    const popular = ['Electricity', 'Gas', 'Water', 'DTH', 'Broadband Postpaid', 'Mobile Postpaid', 'FASTag', 'Insurance', 'Loan', 'LPG Cylinder'];
    const rank = (c) => (popular.indexOf(c.name) + 1) || 99;
    fetch('/api/bbps/categories').then((r) => (r.ok ? r.json() : Promise.reject())).then((list) => {
      services.replaceChildren(...list.sort((a, b) => rank(a) - rank(b)).map((c, i) => {
        const link = document.createElement('a');
        const icon = document.createElement('i');
        link.className = 'service';
        link.href = '/dashboard/bills?category=' + c.id;
        icon.className = 'fas ' + (icons.find(([word]) => c.name.startsWith(word)) || ['', 'fa-file-invoice'])[1];
        link.append(icon, c.name);
        link.hidden = i >= 12;
        return link;
      }));
      const all = byId('services-all');
      all.hidden = list.length <= 12;
      all.addEventListener('click', () => {
        const more = services.querySelectorAll('[hidden]');
        more.forEach((link) => { link.hidden = false; });
        all.hidden = true;
        more[0].focus();
      });
    }).catch(() => { services.textContent = 'Bill payment is not available right now. Please try again in a few minutes.'; });
  }
})();
