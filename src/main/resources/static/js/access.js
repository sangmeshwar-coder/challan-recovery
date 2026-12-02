(function () {
  // open / close dialogs
  document.querySelectorAll('[data-open]').forEach(function (b) {
    b.addEventListener('click', function () { document.getElementById(b.dataset.open).showModal(); });
  });
  document.querySelectorAll('dialog [data-close]').forEach(function (b) {
    b.addEventListener('click', function () { b.closest('dialog').close(); });
  });

  // edit dialog: fill with the clicked user
  var edit = document.getElementById('editDialog');
  if (edit) {
    var form = edit.querySelector('form');
    var base = form.dataset.base;
    var resetBtn = document.getElementById('resetBtn');
    document.querySelectorAll('[data-edit]').forEach(function (btn) {
      btn.addEventListener('click', function () {
        var d = btn.dataset;
        form.action = base + '/' + d.id;
        resetBtn.formAction = base + '/' + d.id + '/reset-2fa';
        document.getElementById('editTitle').textContent = d.email;
        form.elements['role'].value = d.role;
        form.elements['division'].value = d.division || '';
        form.elements['newPassword'].value = '';
        form.elements['piiUnmask'].checked = d.pii === 'true';
        form.elements['active'].checked = d.active === 'true';
        edit.showModal();
      });
    });
    resetBtn.addEventListener('click', function (e) {
      if (!confirm("Remove this user's authenticator? They must set it up again at next login.")) e.preventDefault();
    });
  }

  // search by name, email or role
  var search = document.getElementById('userSearch');
  if (search) {
    search.addEventListener('input', function () {
      var q = search.value.trim().toLowerCase();
      document.querySelectorAll('#userRows tr').forEach(function (tr) {
        tr.hidden = q !== '' && (tr.dataset.search || '').indexOf(q) < 0;
      });
    });
  }

  // audit log: filter by event, and stay at the same scroll position after the page reloads
    var ev = document.getElementById('eventFilter');
    if (ev) {
      ev.addEventListener('change', function () {
        try { sessionStorage.setItem('auditScrollY', String(window.scrollY)); } catch (e) { /* storage blocked: ignore */ }
        location.href = ev.dataset.base + (ev.value ? '?event=' + encodeURIComponent(ev.value) : '');
      });
    }
    try {
      var saved = sessionStorage.getItem('auditScrollY');
      if (saved !== null) {
        sessionStorage.removeItem('auditScrollY');
        window.scrollTo(0, parseInt(saved, 10) || 0);
      }
    } catch (e) { /* storage blocked: ignore */ }
  })();
