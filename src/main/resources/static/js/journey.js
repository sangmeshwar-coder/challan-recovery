/* Plan the journey: draws the journey graph and edits it in the right-hand panel. */
(function () {
	'use strict';

	const root = document.getElementById('jrRoot');
	if (!root) return;

	const base = root.dataset.base;
	const campaignId = root.dataset.campaignId;
	const editable = root.dataset.editable === 'true';
	const audience = Number(root.dataset.audience || 0);
	const api = base + '/' + campaignId + '/journey';
	const csrfToken = document.querySelector('meta[name="_csrf"]')?.content;
	const csrfHeader = document.querySelector('meta[name="_csrf_header"]')?.content;

	const stage = document.getElementById('jrStage');
	const canvas = document.getElementById('jrCanvas');
	const sizer = document.getElementById('jrSizer');
	const panel = document.getElementById('jrPanel');
	const statusEl = document.getElementById('jrStatus');
	const errorsEl = document.getElementById('jrErrors');

	const TYPE_LABEL = { SMS: 'SMS', WHATSAPP: 'WhatsApp', BOT_CALL: 'Bot call', WAIT: 'Wait', DECISION: 'Decision', EXIT: 'Exit' };
	const STATUS_LABEL = {
		DELIVERED_UNPAID: 'Delivered and unpaid',
		FAILED_OR_EXPIRED: 'Failed, rejected or expired',
		NOT_DELIVERED_OR_NOT_READ: 'Not delivered or not read',
		READ_UNPAID: 'Read, not paid',
		PAID: 'Paid (any time)'
	};
	// Statuses the admin can pick. PAID is fixed by the system and never offered in a dropdown.
	const UI_STATUSES = ['DELIVERED_UNPAID', 'FAILED_OR_EXPIRED', 'NOT_DELIVERED_OR_NOT_READ', 'READ_UNPAID'];
	const OP_SIGN = { GTE: '≥', GT: '>', LTE: '≤', LT: '<', EQ: '=' };
	const EXIT_LABEL = { STOP: 'Stop reminders', PAID: 'Paid: all reminders stop', NEXT_CYCLE: 'Join the next cycle' };
	const DEFAULT_LABEL = { SMS: 'SMS reminder', WHATSAPP: 'WhatsApp reminder', BOT_CALL: 'Voice reminder', WAIT: 'Wait', DECISION: 'Total pending ₹500 or more?', EXIT: 'Exit: stop' };

	// Assumed shares used only for the "Illustrative" numbers on the boxes.
	const SHARE = { DELIVERED_UNPAID: 0.88, FAILED_OR_EXPIRED: 0.07, NOT_DELIVERED_OR_NOT_READ: 0.30, READ_UNPAID: 0.62, PAID: 0.03 };
	const NOT_ON_WHATSAPP_SHARE = 0.28;

	let journey = null;
	let selectedId = null;
	let errors = [];
	let dirty = false;
	let estimates = new Map();
	let panMoved = false;
	let userScale = null; // null = fit the whole journey in view; +/- buttons set a fixed zoom
	// ---------- small helpers ----------

	function h(tag, props, ...kids) {
		const el = document.createElement(tag);
		for (const [k, v] of Object.entries(props || {})) {
			if (v === undefined || v === null || v === false) continue;
			if (k === 'class') el.className = v;
			else if (k === 'text') el.textContent = v;
			else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2), v);
			else if (k === 'value') el.value = v;
			else if (k === 'checked') el.checked = true;
			else el.setAttribute(k, v === true ? '' : v);
		}
		for (const kid of kids.flat(Infinity)) {
			if (kid === null || kid === undefined || kid === false) continue;
			el.append(kid.nodeType ? kid : document.createTextNode(String(kid)));
		}
		return el;
	}

	const fmtNum = (n) => Math.round(n || 0).toLocaleString('en-IN');
	const rupees = (paise) => Math.round((paise || 0) / 100).toLocaleString('en-IN');
	const byId = (id) => journey.nodes.find((n) => n.id === id);
	const cfg = (n) => (n.config = n.config || {});
	const isStatusDecision = (n) => n.type === 'DECISION' && (cfg(n).branches || []).some((b) => b.when && b.when.status);
	const nodeText = (n) => (n.label || n.id) + ' (' + TYPE_LABEL[n.type] + ')';

	function setStatus(text) { statusEl.textContent = text || ''; }

	function touch(structural) {
		dirty = true;
		setStatus('Unsaved changes');
		renderCanvas();
		if (structural) renderPanel();
	}

	function postHeaders() {
		const hd = { 'Content-Type': 'application/json' };
		if (csrfToken && csrfHeader) hd[csrfHeader] = csrfToken;
		return hd;
	}

	// ---------- graph helpers ----------

	function edgesOf(n) {
		const out = [];
		if (n.next && byId(n.next)) out.push({ from: n.id, to: n.next, label: '', kind: 'next' });
		for (const b of cfg(n).branches || []) {
			if (b.to && byId(b.to)) {
				const after = b.after_days !== undefined && b.after_days !== null ? ' · day ' + b.after_days : '';
				out.push({ from: n.id, to: b.to, label: (b.label || '') + after, kind: 'branch' });
			}
			if (b.fallback && b.fallback.to && byId(b.fallback.to)) {
				out.push({ from: n.id, to: b.fallback.to, label: 'not on WhatsApp', kind: 'fallback' });
			}
		}
		return out;
	}

	function computeLayers() {
		const depth = new Map();
		const visiting = new Set();
		function visit(id, d) {
			const n = byId(id);
			if (!n || visiting.has(id)) return;
			if ((depth.get(id) ?? -1) >= d) return;
			depth.set(id, d);
			visiting.add(id);
			edgesOf(n).forEach((e) => visit(e.to, d + 1));
			visiting.delete(id);
		}
		visit(journey.start, 0);
		const layers = [];
		const orphans = [];
		for (const n of journey.nodes) {
			if (depth.has(n.id)) {
				(layers[depth.get(n.id)] = layers[depth.get(n.id)] || []).push(n);
			} else {
				orphans.push(n);
			}
		}
		return { layers: layers.filter(Boolean), orphans };
	}

	function estimate(layers) {
		const counts = new Map();
		const add = (id, v) => counts.set(id, (counts.get(id) || 0) + v);
		add(journey.start, audience);
		for (const layer of layers) {
			for (const n of layer) {
				const flow = counts.get(n.id) || 0;
				if (n.next) add(n.next, flow);
				const bs = cfg(n).branches || [];
				if (!bs.length) continue;
				const status = isStatusDecision(n);
				const matched = bs.filter((b) => b.when);
				const weights = bs.map((b) => {
					if (status) return b.when && b.when.status ? SHARE[b.when.status] || 0.1 : 0.1;
					return b.when ? 0.5 / Math.max(1, matched.length) : 0.5;
				});
				const sum = weights.reduce((a, b) => a + b, 0) || 1;
				bs.forEach((b, i) => {
					const part = (flow * weights[i]) / sum;
					const target = b.to ? byId(b.to) : null;
					if (b.fallback && b.fallback.to && target && target.type === 'WHATSAPP') {
						add(b.fallback.to, part * NOT_ON_WHATSAPP_SHARE);
						add(b.to, part * (1 - NOT_ON_WHATSAPP_SHARE));
					} else if (b.to) {
						add(b.to, part);
					}
				});
			}
		}
		return counts;
	}

	// ---------- canvas ----------

	function describe(n) {
		const c = cfg(n);
		switch (n.type) {
			case 'SMS':
			case 'WHATSAPP': return c.template ? 'Template ' + c.template : 'No template chosen';
			case 'BOT_CALL': return 'Retries ' + (c.retries ?? 2) + ' · ' + (c.retry_gap_hours ?? 4) + ' h apart';
			case 'WAIT': return 'Wait ' + (c.wait_hours ?? '?') + ' h';
			case 'DECISION':
				return isStatusDecision(n)
					? 'Report wait up to ' + (c.wait_hours ?? '?') + ' h · ' + (c.branches || []).length + ' branches'
					: (c.branches || []).length + ' branches';
			case 'EXIT':
				return (EXIT_LABEL[c.exit_kind] || 'Choose exit type') + (c.exit_kind === 'NEXT_CYCLE' ? ' · max ' + journey.max_cycles + ' cycles' : '');
			default: return '';
		}
	}

	function nodeCard(n, orphan) {
		const c = cfg(n);
		const errs = errors.filter((e) => e.node_id === n.id);
		const tag = n.type === 'DECISION' ? '◇ Decision' : (c.tag ? c.tag + ' · ' : '') + TYPE_LABEL[n.type];
		const cls = ['jr-node', 't-' + n.type.toLowerCase()];
		if (n.type === 'EXIT') cls.push('kind-' + String(c.exit_kind || 'stop').toLowerCase());
		if (n.id === selectedId) cls.push('selected');
		if (errs.length) cls.push('has-error');
		if (orphan) cls.push('orphan');
		const est = estimates.get(n.id);
		const inLabel = orphan ? null : incomingLabel(n.id);
		return h('button', { type: 'button', class: cls.join(' '), 'data-id': n.id, onclick: () => selectNode(n.id), title: errs.map((e) => e.message).join('\n') },
			inLabel ? h('div', { class: 'jr-inlabel', text: inLabel }) : null,
			h('div', { class: 'jr-tag', text: tag }),
			h('div', { class: 'jr-title', text: n.label || n.id }),
			h('div', { class: 'jr-sub', text: describe(n) }),
			!orphan && est ? h('span', { class: 'jr-est', text: '≈ ' + fmtNum(est) }) : null);
	}

	function renderCanvas() {
		const { layers, orphans } = computeLayers();
		estimates = estimate(layers);
		stage.replaceChildren();

		const audBox = h('div', { class: 'jr-node jr-audience', 'data-id': '__audience' },
			h('div', { class: 'jr-tag', text: 'Audience' }),
			h('div', { class: 'jr-title', text: 'Pending people from screen 1' }),
			h('div', { class: 'jr-sub', text: fmtNum(audience) + ' people' }));
		stage.append(h('div', { class: 'jr-layer' }, audBox));
		layers.forEach((layer) => {
			const lanes = Math.max(1, ...layer.map((n) => edgesOf(n).length));
			const row = h('div', { class: 'jr-layer' }, layer.map((n) => nodeCard(n, false)));
			row.style.marginBottom = (24 + 14 * lanes) + 'px';
			stage.append(row);
		});
		if (orphans.length) {
			stage.append(h('div', { class: 'jr-layer jr-orphans' },
				h('div', { class: 'jr-orphan-title', text: 'Not connected: point a step or branch to these' }),
				orphans.map((n) => nodeCard(n, true))));
		}
		requestAnimationFrame(redraw);
	}

	function currentScale() {
		if (userScale) return userScale;
		const availW = (canvas.clientWidth || 0) - 4;
		const availH = window.innerHeight - canvas.getBoundingClientRect().top - 12;
		return Math.max(0.3, Math.min(1, availW / (stage.offsetWidth || 1), availH / (stage.offsetHeight || 1)));
	}

	function applyScale() {
		const sc = currentScale();
		stage.style.transform = 'scale(' + sc + ')';
		sizer.style.width = Math.ceil(stage.offsetWidth * sc) + 'px';
		sizer.style.height = Math.ceil(stage.offsetHeight * sc) + 'px';
	}

	function redraw() {
		applyScale();
		drawEdges();
	}

	// Position of a box inside the stage, ignoring zoom (offset values are not scaled).
	function offsetIn(el) {
		let x = 0;
		let y = 0;
		let e = el;
		while (e && e !== stage) {
			x += e.offsetLeft;
			y += e.offsetTop;
			e = e.offsetParent;
		}
		return { x, y };
	}

	function drawEdges() {
		stage.querySelector('svg.jr-svg')?.remove();
		const ns = 'http://www.w3.org/2000/svg';
		const svg = document.createElementNS(ns, 'svg');
		svg.setAttribute('class', 'jr-svg');
		svg.setAttribute('width', stage.offsetWidth);
		svg.setAttribute('height', stage.offsetHeight);
		const defs = document.createElementNS(ns, 'defs');
		defs.innerHTML = '<marker id="jrArrow" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="7" markerHeight="7" orient="auto"><path d="M0,0 L8,4 L0,8 z" fill="#8b929e"/></marker>';
		svg.append(defs);

		const pos = (id) => {
			const el = stage.querySelector('[data-id="' + CSS.escape(id) + '"]');
			if (!el) return null;
			const o = offsetIn(el);
			return { x: o.x + el.offsetWidth / 2, top: o.y, bottom: o.y + el.offsetHeight };
		};
		const all = [{ from: '__audience', to: journey.start, label: '', kind: 'next' }];
		journey.nodes.forEach((n) => all.push(...edgesOf(n)));

		const slots = new Map();
		for (const e of all) {
			const a = pos(e.from);
			const b = pos(e.to);
			if (!a || !b || b.top <= a.bottom) continue;
			const slot = slots.get(e.from) || 0;
			slots.set(e.from, slot + 1);
			const ym = a.bottom + 10 + slot * 14;
			const target = byId(e.to);
			const paid = target && target.type === 'EXIT' && cfg(target).exit_kind === 'PAID';
			const path = document.createElementNS(ns, 'path');
			path.setAttribute('d', 'M' + a.x + ' ' + a.bottom + ' V' + ym + ' H' + b.x + ' V' + (b.top - 1));
			path.setAttribute('class', 'jr-edge' + (e.kind === 'fallback' ? ' fallback' : '') + (paid ? ' paid' : ''));
			path.setAttribute('marker-end', 'url(#jrArrow)');
			svg.append(path);
			if (e.label && !(e.kind === 'branch' && incomingLabel(e.to))) {
				const t = document.createElementNS(ns, 'text');
				t.setAttribute('class', 'jr-edge-label');
				t.setAttribute('x', a.x === b.x ? a.x + 6 : (a.x + b.x) / 2);
				t.setAttribute('y', ym - 3);
				t.setAttribute('text-anchor', a.x === b.x ? 'start' : 'middle');
				t.textContent = e.label;
				svg.append(t);
			}
		}
		stage.prepend(svg);
	}

	function selectNode(id) {
		selectedId = id;
		renderCanvas();
		renderPanel();
	}

	// ---------- panel building blocks ----------

	function field(label, input, hint) {
		return h('label', { class: 'jr-field' }, h('span', { class: 'jr-flabel', text: label }), input, hint ? h('small', { text: hint }) : null);
	}
	function textInput(value, onInput, placeholder) {
		return h('input', { type: 'text', value: value ?? '', placeholder, oninput: (e) => onInput(e.target.value) });
	}
	function numInput(value, onInput, min, max) {
		return h('input', {
			type: 'number', value: value ?? '', min, max,
			oninput: (e) => onInput(e.target.value === '' ? undefined : Number(e.target.value))
		});
	}
	function select(options, value, onChange) {
		const s = h('select', { onchange: (e) => onChange(e.target.value) },
			options.map((o) => h('option', { value: o.value, text: o.label })));
		s.value = value ?? '';
		return s;
	}
	function targetOptions(excludeId) {
		return [{ value: '', label: 'Choose a step…' }].concat(
			journey.nodes.filter((n) => n.id !== excludeId).map((n) => ({ value: n.id, label: nodeText(n) })));
	}
	function nextField(n) {
		return field('Then go to', select(targetOptions(n.id), n.next, (v) => { n.next = v || undefined; touch(false); }));
	}

	// ---------- panel ----------

	function renderPanel() {
		panel.replaceChildren();
		const n = selectedId ? byId(selectedId) : null;
		panel.className = 'jr-panel' + (n ? '' : ' neutral');
		if (!n) {
			renderJourneySettings();
		} else {
			panel.append(
				h('div', { class: 'jr-phead' },
					h('div', { class: 'jr-pkind', text: n.type === 'DECISION' ? '◇ Decision' : TYPE_LABEL[n.type] }),
					h('h2', { class: 'jr-ptitle', text: n.label || n.id })),
				h('div', { class: 'jr-pbody' }, panelBody(n)));
		}
		if (!editable) {
			panel.querySelectorAll('input,select,button').forEach((el) => { el.disabled = true; });
		}
	}

	function renderJourneySettings() {
		panel.append(
			h('div', { class: 'jr-phead' },
				h('div', { class: 'jr-pkind', text: 'Journey settings' }),
				h('h2', { class: 'jr-ptitle', text: 'Whole journey' })),
			h('div', { class: 'jr-pbody' },
				h('p', { class: 'jr-hint', text: 'Click any box to edit it. Changes apply to this campaign only and are frozen when you launch.' }),
				field('Journey begins at', select(journey.nodes.map((n) => ({ value: n.id, label: nodeText(n) })), journey.start,
					(v) => { journey.start = v; touch(true); })),
				field('Maximum cycles', numInput(journey.max_cycles, (v) => { journey.max_cycles = v ?? 1; touch(false); }, 1, 12),
					'How many times a still-unpaid person goes through the journey.'),
				field('Days between cycles', numInput(journey.cycle_gap_days, (v) => { journey.cycle_gap_days = v ?? 1; touch(false); }, 1, 90))));
	}

	function panelBody(n) {
		const c = cfg(n);
		const common = [
			field('Name of this step', textInput(n.label, (v) => { n.label = v; touch(false); panel.querySelector('.jr-ptitle').textContent = v || n.id; })),
			n.type !== 'DECISION' && n.type !== 'EXIT'
				? field('Day tag on the box', textInput(c.tag, (v) => { c.tag = v || undefined; touch(false); }, 'e.g. D3'), 'Only a label; timing comes from the decisions.')
				: null
		];
		let specific = [];
		switch (n.type) {
			case 'SMS':
			case 'WHATSAPP':
				specific = [
					field('Template', textInput(c.template, (v) => { c.template = v || undefined; touch(false); }, 'Approved template name'),
						'Not sent yet: the provider\'s configured template is used until the Templates screen exists.'),
					nextField(n)];
				break;
			case 'BOT_CALL':
				specific = [
					field('Retries when not answered', numInput(c.retries, (v) => { c.retries = v; touch(false); }, 0, 5)),
					field('Hours between retries', numInput(c.retry_gap_hours, (v) => { c.retry_gap_hours = v; touch(false); }, 1, 48)),
					field('Call flow id', textInput(c.flow_id, (v) => { c.flow_id = v || undefined; touch(false); }), 'Optional. Used when the voice provider is connected.'),
					nextField(n)];
				break;
			case 'WAIT':
				specific = [
					field('Wait (hours)', numInput(c.wait_hours, (v) => { c.wait_hours = v; touch(false); }, 1, 720)),
					nextField(n)];
				break;
			case 'EXIT':
				specific = [
					field('What happens here', select(Object.entries(EXIT_LABEL).map(([value, label]) => ({ value, label })), c.exit_kind,
						(v) => { c.exit_kind = v || undefined; touch(true); }),
						c.exit_kind === 'NEXT_CYCLE' ? 'Uses the maximum cycles and days between cycles in Journey settings.' : null)];
				break;
			case 'DECISION':
				specific = decisionBody(n);
				break;
		}
		return [common, specific, deleteButton(n)];
	}

	function deleteButton(n) {
		const incoming = journey.nodes.filter((o) => o.id !== n.id && edgesOf(o).some((e) => e.to === n.id)).length;
		const isStart = journey.start === n.id;
		const linear = n.type !== 'DECISION' && n.type !== 'EXIT';
		const blocked = isStart || (!linear && incoming > 0);
		const btn = h('button', { type: 'button', class: 'jr-danger', text: 'Delete this step', disabled: blocked || undefined, onclick: () => removeNode(n.id) });
		return h('div', { class: 'jr-field' }, btn,
			blocked ? h('small', { text: isStart ? 'The first step cannot be deleted.' : 'Point the steps that lead here somewhere else first.' }) : null);
	}

	// ---------- decision panel ----------

	function decisionBody(n) {
		const c = cfg(n);
		c.branches = c.branches || [];
		const status = isStatusDecision(n);
		const out = [
			field('Check', select([{ value: 'STATUS', label: 'Message status' }, { value: 'FIELD', label: 'Amount due' }], status ? 'STATUS' : 'FIELD',
				(v) => changeDecisionType(n, v)))];

		if (status) {
			out.push(
				h('div', { class: 'jr-field' }, h('span', { class: 'jr-flabel', text: 'Wait for the delivery report up to' }),
					h('div', { class: 'jr-inline' }, numInput(c.wait_hours, (v) => { c.wait_hours = v; touch(false); }, 1, 168), 'hours, then treat as expired')));
		}

		const used = c.branches.map((b) => b.when && b.when.status).filter(Boolean);
		const box = h('div', { class: 'jr-branches' },
			h('div', { class: 'jr-bhead' }, h('span', { text: status ? 'If status is…' : 'If…' }), h('span', { text: 'then' })));
		c.branches.forEach((b, i) => box.append(branchRow(n, b, i, status, used)));
		out.push(box);

		const hasElse = c.branches.some((b) => !b.when);
		const adders = [];
		const freeStatuses = UI_STATUSES.filter((s) => !used.includes(s));
		if (status) {
			adders.push(h('button', { type: 'button', class: 'jr-addbtn', text: '+ Add status branch', disabled: !freeStatuses.length || undefined, onclick: () => {
				const code = freeStatuses[0];
				const nb = { label: STATUS_LABEL[code], when: { status: code }, to: firstExitId() };
				const elseIdx = c.branches.findIndex((x) => !x.when);
				c.branches.splice(elseIdx === -1 ? c.branches.length : elseIdx, 0, nb);
				touch(true);
			} }));
		} else {
			adders.push(h('button', { type: 'button', class: 'jr-addbtn', text: '+ Add amount check', onclick: () => {
				const nb = { when: { field: 'TOTAL_PENDING_PAISE', op: 'GTE', value: 50000 }, to: firstExitId() };
				nb.label = autoLabel(nb);
				const elseIdx = c.branches.findIndex((x) => !x.when);
				c.branches.splice(elseIdx === -1 ? c.branches.length : elseIdx, 0, nb);
				touch(true);
			} }));
		}
		if (!hasElse) {
			adders.push(h('button', { type: 'button', class: 'jr-addbtn', text: '+ Add "otherwise"', onclick: () => {
				c.branches.push({ label: 'Otherwise', to: firstExitId() });
				touch(true);
			} }));
		}
		out.push(h('div', { class: 'jr-inline' }, adders));

		return out;
	}

	function firstExitId() {
		const e = journey.nodes.find((x) => x.type === 'EXIT');
		return e ? e.id : undefined;
	}

	function autoLabel(b) {
		if (!b.when) return 'Otherwise';
		if (b.when.status) return STATUS_LABEL[b.when.status];
		const f = b.when.field === 'TOTAL_PENDING_PAISE' ? 'Pending ' : 'Challans ';
		const v = b.when.field === 'TOTAL_PENDING_PAISE' ? '₹' + rupees(b.when.value) : (b.when.value ?? 0);
		return f + (OP_SIGN[b.when.op] || '') + ' ' + v;
	}

	function changeDecisionType(n, type) {
		const c = cfg(n);
		const status = isStatusDecision(n);
		if ((type === 'STATUS') === status) return;
		if (!window.confirm('Changing the check replaces its branches. Continue?')) { renderPanel(); return; }
		const exit = firstExitId();
		if (type === 'STATUS') {
			c.wait_hours = 72;
			c.check_payment_sync = true;
			c.groups = { DELIVERED: ['DELIVRD'], FAILED: ['UNDELIV', 'REJECTD', 'DND-BLOCKED', 'INVALID-NO'], EXPIRED: ['EXPIRED'] };
			c.branches = [
				{ label: STATUS_LABEL.DELIVERED_UNPAID, when: { status: 'DELIVERED_UNPAID' }, to: exit },
				{ label: STATUS_LABEL.FAILED_OR_EXPIRED, when: { status: 'FAILED_OR_EXPIRED' }, to: exit },
				{ label: STATUS_LABEL.PAID, when: { status: 'PAID' }, to: exit }];
		} else {
			c.wait_hours = undefined;
			c.check_payment_sync = undefined;
			c.groups = undefined;
			const b1 = { when: { field: 'TOTAL_PENDING_PAISE', op: 'GTE', value: 50000 }, to: exit };
			b1.label = autoLabel(b1);
			c.branches = [b1, { label: 'Otherwise', to: exit }];
		}
		touch(true);
	}

	function branchRow(n, b, i, status, usedStatuses) {
		const c = cfg(n);
		const target = b.to ? byId(b.to) : null;
		const top = h('div', { class: 'jr-branch-top' });

		if (!b.when) {
			top.append(h('b', { text: 'Otherwise', class: 'jr-flabel' }));
		} else if (b.when.status) {
			if (b.when.status === 'PAID') {
				top.append(h('b', { class: 'jr-flabel', text: STATUS_LABEL.PAID }));
			} else {
				const options = UI_STATUSES
					.filter((s) => s === b.when.status || !usedStatuses.includes(s))
					.map((s) => ({ value: s, label: STATUS_LABEL[s] }));
				top.append(select(options, b.when.status, (v) => { b.when.status = v; b.label = autoLabel(b); touch(true); }));
			}
		} else {
			b.when.field = 'TOTAL_PENDING_PAISE';
			b.when.op = 'GTE';
			top.append(h('div', { class: 'jr-cond' },
				h('span', { class: 'jr-bsub', text: 'Amount due is at least ₹' }),
				h('input', {
					type: 'number', min: 0, value: (b.when.value ?? 0) / 100,
					oninput: (e) => {
						b.when.value = Math.round(Number(e.target.value || 0) * 100);
						b.label = autoLabel(b); touch(false);
					}
				})));
		}
		top.append(h('button', { type: 'button', class: 'jr-rm', title: 'Remove branch', text: '✕', disabled: c.branches.length <= 1 || undefined, onclick: () => { c.branches.splice(i, 1); touch(true); } }));

		const row = h('div', { class: 'jr-branch' }, top);
		const isPaidBranch = b.when && b.when.status === 'PAID';
		const isExitTarget = target && target.type === 'EXIT';

		if (isPaidBranch && isExitTarget) {
			row.append(h('div', { class: 'jr-branch-paid', text: 'Exit · stop all reminders' }));
		} else {
			const targetLine = h('div', { class: 'jr-inline' },
				select(targetOptions(n.id), b.to, (v) => {
					b.to = v || undefined;
					const t = v ? byId(v) : null;
					if (!t || t.type !== 'WHATSAPP') b.fallback = undefined;
					touch(true);
				}));
			if (!isExitTarget) {
				targetLine.append(
					h('span', { class: 'jr-bsub', text: 'Day' }),
					h('input', {
						type: 'number', min: 0, max: 365, class: 'jr-day-input',
						placeholder: '—',
						value: b.after_days ?? '',
						oninput: (e) => { b.after_days = e.target.value === '' ? undefined : Number(e.target.value); touch(false); }
					}));
			}
			row.append(targetLine);
		}

		if (target && target.type === 'WHATSAPP') {
			row.append(h('div', { class: 'jr-inline' }, h('span', { class: 'jr-bsub', text: 'If not on WhatsApp →' }),
				select(targetOptions(n.id), b.fallback ? b.fallback.to : '', (v) => {
					b.fallback = v ? { cause: 'NOT_ON_WHATSAPP', to: v } : undefined;
					touch(false);
				})));
		}
		return row;
	}

	// ---------- add / delete ----------

	function newId(type) {
		const stem = 'n_' + type.toLowerCase();
		let i = 1;
		while (byId(stem + '_' + i)) i++;
		return stem + '_' + i;
	}

	function defaultConfig(type) {
		switch (type) {
			case 'SMS': return { template: 'CHALLAN_PENDING_V2' };
			case 'WHATSAPP': return { template: 'CHALLAN_DETAILS_PAY_V1' };
			case 'BOT_CALL': return { retries: 2, retry_gap_hours: 4 };
			case 'WAIT': return { wait_hours: 24 };
			case 'EXIT': return { exit_kind: 'STOP' };
			default: return {};
		}
	}

	function addNode(type) {
		if (!editable) return;
		const id = newId(type);
		const node = { id, type, label: DEFAULT_LABEL[type], config: defaultConfig(type) };
		const sel = selectedId ? byId(selectedId) : null;
		const linearSel = sel && sel.type !== 'DECISION' && sel.type !== 'EXIT';
		const insertAfter = linearSel && type !== 'EXIT';
		const oldNext = insertAfter ? sel.next : undefined;

		if (type === 'DECISION') {
			const target = oldNext || firstExitId();
			const b1 = { when: { field: 'TOTAL_PENDING_PAISE', op: 'GTE', value: 50000 }, to: target };
			b1.label = autoLabel(b1);
			node.config = { branches: [b1, { label: 'Otherwise', to: target }] };
		} else if (type !== 'EXIT') {
			node.next = oldNext;
		}
		if (insertAfter) sel.next = id;
		journey.nodes.push(node);
		selectedId = id;
		touch(true);
	}

	function removeNode(id) {
		const n = byId(id);
		if (!n || journey.start === id) return;
		const replacement = n.next || undefined;
		for (const o of journey.nodes) {
			if (o.id === id) continue;
			if (o.next === id) o.next = replacement;
			for (const b of cfg(o).branches || []) {
				if (b.to === id) b.to = replacement;
				if (b.fallback && b.fallback.to === id) b.fallback = replacement ? { cause: 'NOT_ON_WHATSAPP', to: replacement } : undefined;
			}
		}
		journey.nodes = journey.nodes.filter((x) => x.id !== id);
		selectedId = null;
		touch(true);
	}

	// ---------- load / save ----------

	function clean(value) {
		if (Array.isArray(value)) return value.map(clean);
		if (value && typeof value === 'object') {
			const out = {};
			for (const [k, v] of Object.entries(value)) {
				if (v === undefined || v === null || v === '') continue;
				out[k] = clean(v);
			}
			return out;
		}
		return value;
	}

	function showErrors() {
		errorsEl.replaceChildren();
		errorsEl.hidden = errors.length === 0;
		for (const e of errors) {
			const n = e.node_id ? byId(e.node_id) : null;
			errorsEl.append(h('li', { text: (n ? (n.label || n.id) + ': ' : '') + e.message, onclick: () => { if (n) selectNode(n.id); } }));
		}
	}

	async function save() {
		if (!editable) return true;
		setStatus('Saving…');
		const res = await fetch(api, { method: 'PUT', headers: postHeaders(), credentials: 'same-origin', body: JSON.stringify(clean(journey)) });
		if (res.ok) {
			errors = [];
			dirty = false;
			showErrors();
			renderCanvas();
			setStatus('Journey saved.');
			return true;
		}
		const body = await res.json().catch(() => ({}));
		errors = body.errors || [];
		showErrors();
		renderCanvas();
		setStatus(errors.length ? 'Fix the problems listed above, then save again.' : (body.message || 'Could not save the journey.'));
		return false;
	}

	function centerScroll() {
		canvas.scrollLeft = Math.max(0, Math.round((sizer.offsetWidth - canvas.clientWidth) / 2));
		canvas.scrollTop = 0;
	}

	const loaderEl = document.getElementById('jrLoader');
	const loaderText = document.getElementById('jrLoaderText');

	function setCanvasLoading(loading, text) {
		if (!loaderEl) return;
		canvas.setAttribute('aria-busy', loading ? 'true' : 'false');
		loaderEl.hidden = !loading;
		if (text && loaderText) loaderText.textContent = text;
		const oldRetry = loaderEl.querySelector('.jr-loader-retry');
		if (oldRetry) oldRetry.remove();
	}

	function showCanvasError(message) {
		if (!loaderEl) return;
		canvas.setAttribute('aria-busy', 'false');
		loaderEl.hidden = false;
		const spinner = loaderEl.querySelector('.jr-spinner');
		if (spinner) spinner.style.display = 'none';
		if (loaderText) loaderText.textContent = message;
		const oldRetry = loaderEl.querySelector('.jr-loader-retry');
		if (oldRetry) oldRetry.remove();
		loaderEl.append(h('button', {
			type: 'button',
			class: 'jr-loader-retry',
			text: 'Retry',
			onclick: () => {
				if (spinner) spinner.style.display = '';
				load();
			}
		}));
	}

	async function load() {
		setCanvasLoading(true, 'Loading journey…');
		try {
			const res = await fetch(api + '/data', { credentials: 'same-origin' });
			if (!res.ok) throw new Error('Load failed');
			journey = await res.json();
			selectedId = null;
			renderCanvas();
			centerScroll();
			renderPanel();
			setCanvasLoading(false);
		} catch (err) {
			setStatus('Could not load the journey.');
			showCanvasError('Could not load the journey. Please try again.');
		}
	}

	async function resetToDefault() {
		if (!editable) return;
		if (!window.confirm('Replace this journey with the default one? Your changes will be lost.')) return;
		setCanvasLoading(true, 'Loading default journey…');
		try {
			const res = await fetch(api + '/default', { credentials: 'same-origin' });
			if (!res.ok) throw new Error('Default load failed');
			journey = await res.json();
			selectedId = null;
			errors = [];
			showErrors();
			touch(true);
		} finally {
			setCanvasLoading(false);
		}
	}

	// ---------- wiring ----------

	document.querySelectorAll('.jr-add[data-type]').forEach((b) => {
		b.disabled = !editable;
		b.addEventListener('click', () => addNode(b.dataset.type));
	});
	document.getElementById('jrSave').addEventListener('click', save);
	document.getElementById('jrReset').addEventListener('click', resetToDefault);
	document.getElementById('jrNext').addEventListener('click', async () => {
		const ok = await save();
		if (ok) setStatus('Journey saved. The bot call rules screen is the next one to build.');
	});
	document.getElementById('jrBack').addEventListener('click', () => {
		if (dirty && !window.confirm('You have unsaved changes. Leave this page?')) return;
		dirty = false;
		window.location.href = base + '/new?draftId=' + encodeURIComponent(campaignId);
	});
	stage.addEventListener('click', (e) => {
		if (panMoved) { panMoved = false; return; }
		if (e.target === stage) { selectedId = null; renderCanvas(); renderPanel(); }
	});
	window.addEventListener('resize', () => requestAnimationFrame(redraw));
	document.getElementById('jrZoomIn').addEventListener('click', () => zoomTo(currentScale() + 0.1, canvas.clientWidth / 2, canvas.clientHeight / 2));
	document.getElementById('jrZoomOut').addEventListener('click', () => zoomTo(currentScale() - 0.1, canvas.clientWidth / 2, canvas.clientHeight / 2));
	document.getElementById('jrFit').addEventListener('click', () => { userScale = null; redraw(); canvas.scrollLeft = 0; canvas.scrollTop = 0; });

	// Zoom around a point of the canvas (ax, ay in pixels from the canvas corner) so that point stays put.
	function zoomTo(next, ax, ay) {
		const old = currentScale();
		const ns = Math.max(0.3, Math.min(1.5, next));
		if (Math.abs(ns - old) < 0.001) return;
		const cr = canvas.getBoundingClientRect();
		const sr = sizer.getBoundingClientRect();
		const px = (cr.left + ax - sr.left) / old;
		const py = (cr.top + ay - sr.top) / old;
		userScale = ns;
		applyScale();
		const sr2 = sizer.getBoundingClientRect();
		canvas.scrollLeft += sr2.left + px * ns - (cr.left + ax);
		canvas.scrollTop += sr2.top + py * ns - (cr.top + ay);
	}
	
	function incomingLabel(id) {
		let label = null;
		let count = 0;
		for (const o of journey.nodes) {
			for (const e of edgesOf(o)) {
				if (e.to !== id) continue;
				count++;
				if (e.kind === 'branch' && e.label) label = e.label;
			}
		}
		return count === 1 ? label : null;
	}

	// Ctrl (or Cmd) + mouse wheel zooms around the pointer; the plain wheel still scrolls.
	canvas.addEventListener('wheel', (e) => {
		if (!e.ctrlKey && !e.metaKey) return;
		e.preventDefault();
		const rect = canvas.getBoundingClientRect();
		zoomTo(currentScale() * (e.deltaY < 0 ? 1.1 : 1 / 1.1), e.clientX - rect.left, e.clientY - rect.top);
	}, { passive: false });

	// Drag the background to move the drawing. Touch screens already scroll by swiping.
	let pan = null;
	canvas.addEventListener('pointerdown', (e) => {
		if (e.button !== 0 || e.pointerType === 'touch' || e.target.closest('.jr-node')) return;
		pan = { x: e.clientX, y: e.clientY, left: canvas.scrollLeft, top: canvas.scrollTop };
		panMoved = false;
		canvas.classList.add('panning');
		try { canvas.setPointerCapture(e.pointerId); } catch (err) { /* not every pointer can be captured */ }
	});
	canvas.addEventListener('pointermove', (e) => {
		if (!pan) return;
		const dx = e.clientX - pan.x;
		const dy = e.clientY - pan.y;
		if (Math.abs(dx) + Math.abs(dy) > 4) panMoved = true;
		canvas.scrollLeft = pan.left - dx;
		canvas.scrollTop = pan.top - dy;
	});
	const endPan = () => { pan = null; canvas.classList.remove('panning'); };
	canvas.addEventListener('pointerup', endPan);
	canvas.addEventListener('pointercancel', endPan);
	window.addEventListener('beforeunload', (e) => { if (dirty) { e.preventDefault(); e.returnValue = ''; } });

	if (!editable) {
		document.getElementById('jrFrozen').hidden = false;
		['jrSave', 'jrReset'].forEach((id) => { document.getElementById(id).hidden = true; });
	}

	load();
})();