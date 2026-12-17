(function () {
  const $ = (id) => document.getElementById(id);
  const base = '/admin/campaigns/rule-sets';
  const csrfToken = document.querySelector('meta[name="_csrf"]')?.content;
  const csrfHeader = document.querySelector('meta[name="_csrf_header"]')?.content;

  const select = $('ruleSetSelect');
  const btnSave = $('btnSaveRuleSet');
  const btnUpdate = $('btnUpdateRuleSet');
  const btnDelete = $('btnDeleteRuleSet');
  const idField = $('ruleSetId');
  const dlg = $('ruleSetDialog');
  let currentAction = null;
  let loaded = null;   // { id, name, description } of the set currently loaded

  function headers() {
    const h = { 'Content-Type': 'application/json', 'Accept': 'application/json' };
    if (csrfHeader && csrfToken) h[csrfHeader] = csrfToken;
    return h;
  }

  function notify(msg, type) {
    if (window.showToast) window.showToast(msg, type);
  }

  function syncButtons() {
    const has = !!select.value;
    btnUpdate.hidden = !has;
    btnDelete.hidden = !has;
  }

  // ---------- dialog ----------
  function openDialog(cfg) {
    $('rsTitle').textContent = cfg.title;
    $('rsMsg').textContent = cfg.message || '';
    $('rsMsg').hidden = !cfg.message;
    $('rsFields').hidden = !cfg.fields;
    $('rsError').hidden = true;
    $('rsName').value = cfg.name || '';
    $('rsDesc').value = cfg.desc || '';
    const ok = $('rsOk');
    ok.textContent = cfg.okLabel;
    ok.className = 'ua-btn ' + (cfg.danger ? 'rs-danger' : 'primary');
    currentAction = cfg.onOk;
    dlg.showModal();
    if (cfg.fields) $('rsName').focus();
  }

  async function submitDialog() {
    $('rsOk').disabled = true;
    try {
      const err = await currentAction();
      if (err) {
        $('rsError').textContent = err;
        $('rsError').hidden = false;
      } else {
        dlg.close();
      }
    } catch (e) {
      $('rsError').textContent = 'Something went wrong. Please try again.';
      $('rsError').hidden = false;
    } finally {
      $('rsOk').disabled = false;
    }
  }

  $('rsOk').addEventListener('click', submitDialog);
  $('rsCancel').addEventListener('click', () => dlg.close());
  $('rsName').addEventListener('keydown', (e) => {
    if (e.key === 'Enter') { e.preventDefault(); submitDialog(); }
  });

  // ---------- list ----------
  async function refreshList(selectId) {
    const res = await fetch(base, { credentials: 'same-origin' });
    if (!res.ok) return;
    const items = await res.json();
    select.innerHTML = '<option value="">Load a saved rule set…</option>';
    items.forEach(i => {
      const o = document.createElement('option');
      o.value = i.id;
      o.textContent = i.name;
      select.appendChild(o);
    });
    const targetId = selectId != null ? String(selectId) : (idField.value ? String(idField.value) : '');
    const match = targetId ? items.find(i => String(i.id) === targetId) : null;
    if (match) {
      select.value = String(match.id);
      loaded = { id: match.id, name: match.name, description: match.description };
    } else {
      select.value = '';
      if (targetId) idField.value = '';
      loaded = null;
    }
    syncButtons();
  }

  // ---------- save as new ----------
  btnSave.addEventListener('click', () => openDialog({
    title: 'Save as new rule set',
    fields: true,
    okLabel: 'Save',
    onOk: async () => {
      const name = $('rsName').value.trim();
      if (!name) return 'Please enter a name.';
      const res = await fetch(base, {
        method: 'POST',
        headers: headers(),
        credentials: 'same-origin',
        body: JSON.stringify({
          name: name,
          description: $('rsDesc').value.trim(),
          rules: window.collectFilterState()
        })
      });
      if (res.status === 409) return 'A rule set with this name already exists.';
      if (!res.ok) return 'Could not save the rule set. Please try again.';
      const saved = await res.json();
      await refreshList(saved.id);
      loaded = { id: saved.id, name: saved.name, description: saved.description };
      idField.value = saved.id;
      notify('Rule set “' + saved.name + '” saved.');
      return null;
    }
  }));

  // ---------- update ----------
  btnUpdate.addEventListener('click', () => {
    if (!loaded) return;
    openDialog({
      title: 'Update rule set',
      message: 'This replaces the saved rules with what is on the page now. Campaigns already launched are not affected.',
      fields: true,
      name: loaded.name,
      desc: loaded.description,
      okLabel: 'Update',
      onOk: async () => {
        const name = $('rsName').value.trim();
        if (!name) return 'Please enter a name.';
        const res = await fetch(base + '/' + loaded.id, {
          method: 'PUT',
          headers: headers(),
          credentials: 'same-origin',
          body: JSON.stringify({
            name: name,
            description: $('rsDesc').value.trim(),
            rules: window.collectFilterState()
          })
        });
        if (res.status === 409) return 'Another rule set already uses this name.';
        if (!res.ok) return 'Could not update the rule set. Please try again.';
        const saved = await res.json();
        await refreshList(saved.id);
        loaded = { id: saved.id, name: saved.name, description: saved.description };
        idField.value = saved.id;
        notify('Rule set “' + saved.name + '” updated.');
        return null;
      }
    });
  });

  // ---------- load ----------
  select.addEventListener('change', async () => {
    syncButtons();
    if (!select.value) { idField.value = ''; loaded = null; return; }
    const res = await fetch(base + '/' + select.value, { credentials: 'same-origin' });
    if (!res.ok) { notify('Could not load that rule set.', 'error'); return; }
    const detail = await res.json();
    window.applyFilterState(detail.rules);
    loaded = { id: detail.id, name: detail.name, description: detail.description };
    idField.value = detail.id;
    notify('Loaded rule set “' + detail.name + '”.');
  });

  // ---------- delete ----------
  btnDelete.addEventListener('click', () => {
    if (!loaded) return;
    openDialog({
      title: 'Delete rule set',
      message: 'Delete “' + loaded.name + '”? Campaigns already launched with it are not affected.',
      okLabel: 'Delete',
      danger: true,
      onOk: async () => {
        const res = await fetch(base + '/' + loaded.id, { method: 'DELETE', headers: headers(), credentials: 'same-origin' });
        if (!res.ok) return 'Could not delete the rule set.';
        idField.value = '';
        loaded = null;
        await refreshList();
        notify('Rule set deleted.');
        return null;
      }
    });
  });

  // Editing filters after loading unlinks the campaign from the saved set,
  // but the set stays selected so "Update" still targets it.
  const card = document.querySelector('.ruleset-bar').closest('.camp-card');
  const unlink = (e) => { if (!e.target.closest('.ruleset-bar')) idField.value = ''; };
  card.addEventListener('input', unlink);
  card.addEventListener('change', unlink);
  card.addEventListener('click', (e) => {
    if (e.target.closest('.camp-chip, .rule-del, .camp-add-rule, [data-remove-cond], #clearAgeBtn, #clearDivBtn')) unlink(e);
  });

  window.addEventListener('pageshow', (e) => {
    if (e.persisted) refreshList(idField.value || select.value);
  });

  refreshList();
})();