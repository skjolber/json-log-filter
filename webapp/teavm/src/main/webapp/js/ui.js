/* ── TeaVM bridge ─────────────────────────────────────────────
	 Capture @JSExport globals immediately after app.js loads so no
	 later page function can shadow the names.
	 applyFilter is also captured for the synchronous fallback path. */
var _teaVMApplyFilter    = applyFilter;
var _teaVMGetFilterClass = getFilterClass;
window.JsonFilterApp = {
	getFilterClass: function() { return _teaVMGetFilterClass.apply(null, arguments); }
};

/* ── Web Worker — off-main-thread filtering ───────────────── */
var _filterWorker = null;
var _workerBusy   = false;
var _pendingJob   = null; /* only the latest queued job matters */
var _debounceTimer = null;
var DEBOUNCE_MS   = 150;
/* A run which takes longer is stopped, so that a filter which never returns cannot block every later run */
var WORKER_TIMEOUT_MS = 10000;
var _workerTimer  = null;

function _startFilterWorker() {
	var worker = new Worker('js/worker.js');
	_filterWorker = worker;
	worker.onmessage = function(e) {
		if (worker !== _filterWorker) return;
		_workerDone();
		_applyFilterResult(e.data.result, e.data.ms, e.data.prettyPrint, e.data.filteredLen, e.data.inputLen);
		_dispatchPendingJob();
	};
	worker.onerror = function(e) {
		if (worker !== _filterWorker) return;
		_workerDone();
		document.getElementById('status').textContent = 'Worker error: ' + e.message;
		_dispatchPendingJob();
	};
}

function _workerDone() {
	_workerBusy = false;
	if (_workerTimer) { clearTimeout(_workerTimer); _workerTimer = null; }
}

function _dispatchPendingJob() {
	if (_pendingJob) { var job = _pendingJob; _pendingJob = null; _dispatchJob(job); }
}

try {
	_startFilterWorker();
} catch(e) {
	/* file:// origin or other restriction — worker unavailable, use sync fallback */
}

function _dispatchJob(job) {
	if (_filterWorker) {
		_workerBusy = true;
		_filterWorker.postMessage(job);
		_workerTimer = setTimeout(function() {
			/* the filter did not return: replace the worker, and go on with the latest input */
			_workerTimer = null;
			_filterWorker.terminate();
			_startFilterWorker();
			_workerBusy = false;
			document.getElementById('status').textContent = 'Stopped: the filter did not return within ' + (WORKER_TIMEOUT_MS / 1000) + ' s.';
			_dispatchPendingJob();
		}, WORKER_TIMEOUT_MS);
		return;
	}
	/* Synchronous fallback (e.g. file:// protocol) */
	var t0 = performance.now();
	var result;
	try {
		result = _teaVMApplyFilter(
			job.input,
			job.anonymizeKeys, job.pruneKeys,
			job.anonymizePaths, job.prunePaths,
			job.maxStringLength, job.maxSize,
			job.removeWhitespace,
			job.anonymizeMessage, job.pruneMessage,
			job.truncateMessage, job.maxPathMatches
		);
	} catch(e) {
		result = 'Error: ' + e.message;
	}
	var ms = (performance.now() - t0).toFixed(2);
	var filteredLen = result.length;
	if (job.prettyPrint && result && !result.startsWith('Error:')) {
		result = prettyPrintJson(result, job.indent);
	}
	_applyFilterResult(result, ms, job.prettyPrint, filteredLen, job.inputLen);
	_dispatchPendingJob();
}

function _collectArgs() {
	return {
		input:          val('inputJson').replace(/^\s*\uFEFF/, ''),
		anonymizeKeys:  val('anonymizeKeys'),
		pruneKeys:      val('pruneKeys'),
		anonymizePaths: val('anonymizePaths'),
		prunePaths:     val('prunePaths'),
		maxStringLength: intVal('maxStringLength'),
		maxSize:        intVal('maxSize'),
		removeWhitespace: boolVal('removeWhitespace'),
		anonymizeMessage: val('anonymizeMessage'),
		pruneMessage:   val('pruneMessage'),
		truncateMessage: val('truncateMessage'),
		maxPathMatches: intVal('maxPathMatches'),
		prettyPrint:    boolVal('prettyPrint'),
		indent:         val('indentStyle'),
		inputLen:       val('inputJson').length
	};
}

function _applyFilterResult(result, ms, prettyPrint, filteredLen, inputLen) {
	var out    = document.getElementById('outputJson');
	var status = document.getElementById('status');
	var timing = document.getElementById('filterTiming');

	status.textContent = '';
	out.className      = 'code-input';
	out.value = result;
	document.getElementById('outputSizer').textContent = (result || '') + '\n';
	updateOutputHighlight(result, false);

	if (result && result.startsWith('Error:')) {
		out.classList.add('error');
		updateOutputHighlight(result, true);
		status.textContent = result;
		timing.textContent = '';
		updateOutputCount(inputLen, -1, -1);
	} else {
		timing.textContent = ' (' + ms + ' ms)';
		updateOutputCount(inputLen, filteredLen, prettyPrint ? result.length : -1);
	}
}

/* ── Helpers ──────────────────────────────────────────────── */
function val(id)        { return document.getElementById(id).value; }
function intVal(id)     { var v = parseInt(val(id), 10); return isNaN(v) ? -1 : v; }
function boolVal(id)    { return document.getElementById(id).checked; }
function setVal(id, v)  { document.getElementById(id).value   = v; }
function setChk(id, v)  { document.getElementById(id).checked = v; }

/* ── Char counts ──────────────────────────────────────────── */
function updateInputCount() {
	var n = document.getElementById('inputJson').value.length;
	document.getElementById('inputCharCount').textContent = n.toLocaleString();
}

/* ── JSON validation worker ───────────────────────────────── */
var _validateWorker = (function() {
	try {
		var blob = new Blob([
			'self.onmessage = function(e) {' +
			'  try { JSON.parse(e.data); self.postMessage({ ok: true }); }' +
			'  catch(err) { self.postMessage({ ok: false, msg: err.message }); }' +
			'};'
		], { type: 'application/javascript' });
		return new Worker(URL.createObjectURL(blob));
	} catch(e) { return null; }
})();
var _validateTimer = null;

function _setValidationState(ok, msg) {
	var errEl   = document.getElementById('inputJsonError');
	var inputDot  = document.getElementById('inputDot');
	var outputDot = document.getElementById('outputDot');
	if (ok) {
		errEl.textContent    = '';
		inputDot.className   = 'dot dot-green';
		outputDot.className  = 'dot dot-green';
	} else {
		errEl.textContent    = '⚠ ' + msg;
		inputDot.className   = 'dot dot-red';
		outputDot.className  = 'dot dot-red';
	}
}

function validateInputJson() {
	var text  = document.getElementById('inputJson').value.trim();

	if (!text) {
		document.getElementById('inputJsonError').textContent = '';
		document.getElementById('inputDot').className  = 'dot dot-orange';
		document.getElementById('outputDot').className = 'dot dot-green';
		if (_validateTimer) { clearTimeout(_validateTimer); _validateTimer = null; }
		return;
	}

	/* Debounce: wait until typing pauses before validating */
	if (_validateTimer) clearTimeout(_validateTimer);
	_validateTimer = setTimeout(function() {
		_validateTimer = null;
		var current = document.getElementById('inputJson').value.trim();
		if (!current) return;
		if (_validateWorker) {
			_validateWorker.onmessage = function(e) {
				/* Ignore stale results if input changed again */
				if (current !== document.getElementById('inputJson').value.trim()) return;
				_setValidationState(e.data.ok, e.data.msg);
			};
			_validateWorker.postMessage(current);
		} else {
			/* Fallback: synchronous */
			try {
				JSON.parse(current);
				_setValidationState(true);
			} catch(e) {
				_setValidationState(false, e.message);
			}
		}
	}, 200);
}

function updateOutputCount(inputLen, filteredLen, prettyLen) {
	var el = document.getElementById('outputCharCount');
	el.className = 'char-count';
	if (filteredLen < 0) { el.textContent = '—'; return; }

	/* Base: filtered size vs input size */
	var text = filteredLen.toLocaleString();
	if (inputLen > 0 && filteredLen !== inputLen) {
		var diff = inputLen - filteredLen;
		var pct  = 100 - Math.round(Math.abs(diff) / inputLen * 100);
		if (diff > 0) {
			text += ' (' + pct + '%)';
			el.classList.add('reduced');
		} else {
			text += '  (+' + Math.abs(diff).toLocaleString() + ')';
			el.classList.add('grown');
		}
	}

	/* Append pretty-printed size when it differs */
	if (prettyLen >= 0) {
		text += '  →  ' + prettyLen.toLocaleString() + ' pretty';
	}

	el.textContent = text;
}

/* ── Persistence (localStorage) ──────────────────────────── */
var STORAGE_KEY  = 'jlf_v1';
var PERSIST_TEXT = [
	'anonymizeKeys', 'anonymizePaths', 'anonymizeMessage',
	'pruneKeys', 'prunePaths', 'pruneMessage',
	'maxStringLength', 'maxSize', 'maxPathMatches', 'truncateMessage',
	'indentStyle'
];
var PERSIST_BOOL = ['removeWhitespace', 'prettyPrint', 'syntaxHighlight', 'liveFilter', 'darkMode'];

function saveSettings() {
	try {
		var s = {};
		PERSIST_TEXT.forEach(function(id) { s[id] = document.getElementById(id).value; });
		PERSIST_BOOL.forEach(function(id) { s[id] = document.getElementById(id).checked; });
		localStorage.setItem(STORAGE_KEY, JSON.stringify(s));
	} catch(e) {}
}

function loadSettings() {
	try {
		var raw = localStorage.getItem(STORAGE_KEY);
		if (!raw) return false;
		var s = JSON.parse(raw);
		/* Older versions stored the unfiltered document alongside the settings. */
		if (s.inputJson !== undefined) {
			delete s.inputJson;
			localStorage.setItem(STORAGE_KEY, JSON.stringify(s));
		}
		PERSIST_TEXT.forEach(function(id) { if (s[id] !== undefined) document.getElementById(id).value   = s[id]; });
		PERSIST_BOOL.forEach(function(id) { if (s[id] !== undefined) document.getElementById(id).checked = s[id]; });
		return true;
	} catch(e) { return false; }
}

/* ── Syntax highlighting ──────────────────────────────────── */
function highlightJSON(text) {
	function escapeHtml(s) {
		return s.replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;');
	}
	var end = 0, html = '';
	text.replace(
		/("(?:\\.|[^"\\])*")(\s*:)?|(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)|\b(true|false|null)\b|([{}\[\],:])/g,
		function(m, str, colon, num, kw, punct, offset) {
			var cls = str !== undefined ? (colon ? 'j-key' : 'j-str') :
				(num !== undefined ? 'j-num' : (kw !== undefined ? 'j-kw' : 'j-punct'));
			html += escapeHtml(text.slice(end, offset)) + '<span class="' + cls + '"' +
				(punct ? '' : ' data-json-offset="' + offset + '"') + '>' +
				escapeHtml(str === undefined ? m : str) + '</span>' + (colon || '');
			end = offset + m.length;
		}
	);
	return html + escapeHtml(text.slice(end));
}

/* The overlays are hidden while highlighting is off, but the right-click menu
 * needs the tokens. So only render them then, or when highlighting is enabled. */
var staleHighlight = { input: false, output: false };

function deferHighlight(editor) {
	if (document.getElementById('syntaxHighlight').checked) return false;
	document.getElementById(editor + 'Highlight').textContent = '';
	staleHighlight[editor] = true;
	return true;
}

function updateInputHighlight() {
	if (!deferHighlight('input')) renderInputHighlight();
}

function updateOutputHighlight(text, isError) {
	document.getElementById('outputHighlight').classList.toggle('error', isError);
	if (!deferHighlight('output')) renderOutputHighlight(text, isError);
}

function renderStaleHighlight(editor) {
	if (!staleHighlight[editor]) return;
	if (editor === 'input') {
		renderInputHighlight();
	} else {
		var ta = document.getElementById('outputJson');
		renderOutputHighlight(ta.value, ta.classList.contains('error'));
	}
}

function renderInputHighlight() {
	staleHighlight.input = false;
	var ta  = document.getElementById('inputJson');
	var pre = document.getElementById('inputHighlight');
	var st  = ta.scrollTop, sl = ta.scrollLeft;
	pre.innerHTML = ta.value ? highlightJSON(ta.value) : '';
	pre.scrollTop  = st;
	pre.scrollLeft = sl;
}

function renderOutputHighlight(text, isError) {
	staleHighlight.output = false;
	var ta  = document.getElementById('outputJson');
	var pre = document.getElementById('outputHighlight');
	var st  = ta.scrollTop, sl = ta.scrollLeft;
	if (isError || !text) {
		pre.textContent = text || '';
	} else {
		pre.innerHTML = highlightJSON(text);
	}
	pre.scrollTop  = st;
	pre.scrollLeft = sl;
}

/* ── Filter implementation name ──────────────────────────── */
function updateFilterImpl() {
	var el = document.getElementById('filterImpl');
	if (!el) return;
	try {
		var name = JsonFilterApp.getFilterClass(
			val('anonymizeKeys'), val('pruneKeys'),
			val('anonymizePaths'), val('prunePaths'),
			intVal('maxStringLength'), intVal('maxSize'),
			boolVal('removeWhitespace'),
			val('anonymizeMessage'), val('pruneMessage'),
			val('truncateMessage'), intVal('maxPathMatches')
		);
		el.textContent = name || '—';
	} catch(e) { el.textContent = '—'; }
}

/* ── Builder code export ─────────────────────────────────── */
function buildFilterCode(settings, backend, language) {
	var jackson = backend === 'jackson';
	if (jackson && settings.maxPathMatches > 0) {
		throw new Error('Jackson does not support Max path matches. Choose Core or clear the limit to export.');
	}
	var kotlin = language === 'kotlin';
	var builder = jackson ? 'JacksonJsonLogFilterBuilder' : 'DefaultJsonLogFilterBuilder';
	var packageName = jackson ? 'jackson' : 'core';
	var terminator = kotlin ? '' : ';';
	var declaration = kotlin ? 'val filter: JsonFilter' : 'JsonFilter filter';
	var code = [
		'import com.github.skjolber.jsonfilter.JsonFilter' + terminator,
		'import com.github.skjolber.jsonfilter.' + packageName + '.' + builder + terminator,
		'',
		declaration + ' = ' + builder + '.newBuilder()'
	];

	function addCall(method, args) {
		code.push('    .' + method + '(' + args.join(', ') + ')');
	}

	function stringLiteral(value) {
		var literal = JSON.stringify(value);
		if (!kotlin) return literal;
		// Keep escaped backslashes intact, spell out form feed, and escape Kotlin templates.
		return literal.replace(/\\\\|\\f|\$/g, function(token) {
			if (token === '\\f') return '\\u000c';
			return token === '$' ? '\\$' : token;
		});
	}

	// Match JsonFilterApp.buildFilter, including the order of keys and paths.
	['AnonymizeKeys', 'PruneKeys', 'AnonymizePaths', 'PrunePaths'].forEach(function(name) {
		var field = name[0].toLowerCase() + name.slice(1);
		var rules = settings[field].split(/[,\r\n]/).map(function(rule) {
			// Java String.trim() removes code units up to U+0020.
			return rule.replace(/^[\x00-\x20]+|[\x00-\x20]+$/g, '');
		}).filter(Boolean);
		if (rules.length) addCall('with' + name, rules.map(stringLiteral));
	});

	function addLimit(method, value) {
		if (value > 2147483647) throw new Error('Filter limits must fit in a Java int.');
		if (value > 0) addCall(method, [value]);
	}
	addLimit('withMaxStringLength', settings.maxStringLength);
	// -1 is no limit; the builder rejects any other size below 2, which Apply shows as an error
	if (settings.maxSize < 2 && settings.maxSize !== -1) {
		throw new Error('Max size must be at least 2. Change or clear the limit to export.');
	}
	addLimit('withMaxSize', settings.maxSize);
	if (settings.removeWhitespace) addCall('withRemoveWhitespace', ['true']);
	addLimit('withMaxPathMatches', settings.maxPathMatches);

	[['anonymizeMessage', 'withAnonymizeMessage'], ['pruneMessage', 'withPruneMessage'],
		['truncateMessage', 'withTruncateMessage']].forEach(function(option) {
		var value = settings[option[0]];
		if (value) addCall(option[1], [stringLiteral(value)]);
	});

	code.push('    .build()' + terminator);
	return code.join('\n');
}

function setupCodeDialog() {
	var dialog = document.getElementById('codeDialog');
	var code = document.getElementById('filterCode');
	var status = document.getElementById('codeStatus');
	var copy = document.getElementById('copyCodeBtn');

	function render() {
		try {
			var builder = dialog.querySelector('[name="codeBuilder"]:checked').value;
			var language = dialog.querySelector('[name="codeLanguage"]:checked').value;
			code.value = buildFilterCode(_collectArgs(), builder, language);
			copy.disabled = false;
			status.textContent = document.getElementById('filterImpl').textContent === '—' ?
				'Check your filter settings before using this code.' : '';
		} catch (e) {
			code.value = '';
			copy.disabled = true;
			status.textContent = e.message;
		}
	}

	document.getElementById('getCodeBtn').addEventListener('click', function() {
		render();
		dialog.showModal();
	});
	dialog.querySelector('.code-options').addEventListener('change', render);
	copy.addEventListener('click', async function() {
		try {
			await navigator.clipboard.writeText(code.value);
			status.textContent = 'Copied to clipboard.';
		} catch (e) {
			code.focus();
			code.select();
			status.textContent = 'Code selected. Use your keyboard shortcut to copy it.';
		}
	});
}

/* ── Apply filter (dispatches to worker) ─────────────────── */
function runFilter() {
	var out    = document.getElementById('outputJson');
	var status = document.getElementById('status');

	if (!val('inputJson').trim()) {
		if (_debounceTimer) { clearTimeout(_debounceTimer); _debounceTimer = null; }
		_pendingJob = null;
		if (_workerBusy) {
			_filterWorker.terminate();
			_workerDone();
			_startFilterWorker();
		}
		out.value          = '';
		out.className      = 'code-input';
		status.textContent = '';
		document.getElementById('filterTiming').textContent = '';
		document.getElementById('outputSizer').textContent  = '\n';
		updateOutputHighlight('', false);
		updateOutputCount(-1, -1, -1);
		return;
	}

	/* Cancel any pending debounced call — this invocation wins */
	if (_debounceTimer) { clearTimeout(_debounceTimer); _debounceTimer = null; }

	status.textContent = '';
	out.className      = 'code-input';
	updateInputCount();

	var job = _collectArgs();
	if (_workerBusy) {
		_pendingJob = job; /* replace any previously queued job */
	} else {
		_dispatchJob(job);
	}
}

/* Debounced entry point used by the live-input handler.
	 Replaces any unstarted scheduled run so only the last edit fires. */
function _scheduleLiveFilter() {
	if (_debounceTimer) { clearTimeout(_debounceTimer); }
	if (_workerBusy) {
		/* Worker is running — update pending job immediately so the
			 already-running job's completion dispatches the latest input. */
		_pendingJob = _collectArgs();
		_debounceTimer = null;
	} else {
		_debounceTimer = setTimeout(function() {
			_debounceTimer = null;
			runFilter();
		}, DEBOUNCE_MS);
	}
}

/* ── Dark mode ────────────────────────────────────────────── */
function applyTheme(dark) {
	document.documentElement.dataset.theme = dark ? 'dark' : 'light';
}

/* ── Syntax highlight toggle ──────────────────────────────── */
function setupHighlightToggle() {
	var chk   = document.getElementById('syntaxHighlight');
	var panel = document.getElementById('ioPanel');
	function apply() {
		panel.classList.toggle('no-highlight', !chk.checked);
		if (chk.checked) {
			updateInputHighlight();
			var outTa = document.getElementById('outputJson');
			updateOutputHighlight(outTa.value, outTa.classList.contains('error'));
		}
	}
	chk.addEventListener('change', apply);
	apply();
}

/* ── Live filtering & field listeners ────────────────────── */
function setupLiveFilter() {
	var liveCheckbox = document.getElementById('liveFilter');
	var applyBtn     = document.getElementById('applyBtn');

	/* Keep truncateMessage single-line: suppress Enter, strip newlines on paste */
	var truncTa = document.getElementById('truncateMessage');
	truncTa.addEventListener('keydown', function(e) {
		if (e.key === 'Enter') e.preventDefault();
	});
	truncTa.addEventListener('input', function() {
		var v = this.value;
		if (v.indexOf('\n') !== -1) {
			var pos = this.selectionStart;
			this.value = v.replace(/\n/g, '');
			this.selectionStart = this.selectionEnd = pos - 1;
		}
	});

	function syncButton() {
		applyBtn.style.display = liveCheckbox.checked ? 'none' : 'block';
	}
	liveCheckbox.addEventListener('change', function() {
		syncButton();
		if (liveCheckbox.checked) runFilter();
	});

	/* Settings fields — always update impl name; run filter only when live */
	var filterFields = [
		'anonymizeKeys', 'pruneKeys', 'anonymizePaths', 'prunePaths',
		'maxStringLength', 'maxSize', 'removeWhitespace', 'prettyPrint', 'indentStyle',
		'anonymizeMessage', 'pruneMessage', 'truncateMessage', 'maxPathMatches'
	];
	filterFields.forEach(function(id) {
		var el = document.getElementById(id);
		if (!el) return;
		el.addEventListener('input',  function() { updateFilterImpl(); if (liveCheckbox.checked) runFilter(); });
		el.addEventListener('change', function() { updateFilterImpl(); if (liveCheckbox.checked) runFilter(); });
	});

	/* Input JSON — refresh highlight/count always; filter when live */
	var inputTa  = document.getElementById('inputJson');
	var inputPre = document.getElementById('inputHighlight');
	var cursorEl = document.getElementById('inputCursorPos');
	var errBadge = document.getElementById('inputJsonError');

	function updateCursorPos() {
		var pos   = inputTa.selectionStart;
		var text  = inputTa.value.substring(0, pos);
		var line  = text.split('\n').length;
		var col   = pos - text.lastIndexOf('\n');
		cursorEl.textContent = line + ':' + col;
	}

	function updateFloatingBadgePos() {
		var wrapperRect = inputTa.parentElement.getBoundingClientRect();
		var pad = parseFloat(getComputedStyle(document.documentElement).fontSize) * 0.35;

		/* cursor badge: sticks to top */
		var top = Math.max(pad, -wrapperRect.top + pad);
		top = Math.min(top, wrapperRect.height - cursorEl.offsetHeight - pad);
		cursorEl.style.top = top + 'px';
		var inView = wrapperRect.bottom > 0 && wrapperRect.top < window.innerHeight;
		cursorEl.classList.toggle('visible', inView);

		/* error badge: sticks to bottom */
		var viewportBottom = window.innerHeight;
		var wrapperBottom  = wrapperRect.bottom;
		var bottom = Math.max(pad, wrapperBottom - viewportBottom + pad);
		bottom = Math.min(bottom, wrapperRect.height - errBadge.offsetHeight - pad);
		errBadge.style.bottom = bottom + 'px';
	}
	window.addEventListener('scroll', updateFloatingBadgePos, { passive: true });

	inputTa.addEventListener('input', function() {
		document.getElementById('filterTiming').textContent = '';
		updateInputCount();
		updateInputHighlight();
		validateInputJson();
		updateCursorPos();
		document.getElementById('inputSizer').textContent = inputTa.value + '\n';
		if (!inputTa.value.trim()) runFilter();
		else if (liveCheckbox.checked) _scheduleLiveFilter();
	});
	inputTa.addEventListener('keyup',    updateCursorPos);
	inputTa.addEventListener('click',    updateCursorPos);
	inputTa.addEventListener('focus',    updateCursorPos);
	inputTa.addEventListener('select',   updateCursorPos);
	inputTa.addEventListener('scroll', function() {
		inputPre.scrollTop  = inputTa.scrollTop;
		inputPre.scrollLeft = inputTa.scrollLeft;
	});

	var outputTa  = document.getElementById('outputJson');
	var outputPre = document.getElementById('outputHighlight');
	outputTa.addEventListener('scroll', function() {
		outputPre.scrollTop  = outputTa.scrollTop;
		outputPre.scrollLeft = outputTa.scrollLeft;
	});

	syncButton();
	updateInputHighlight();
	document.getElementById('inputSizer').textContent = inputTa.value + '\n';
	validateInputJson();
	runFilter();
	updateFilterImpl();
}

/* ── Per-section examples ─────────────────────────────────── */
var sectionExamples = {
	anonymize: {
		input: JSON.stringify({
			user: { name: "Alice Smith", email: "alice@example.com",
							password: "s3cr3t!", ssn: "123-45-6789" },
			session: { token: "Bearer x.y.z" }
		}, null, 2),
		anonymizeKeys: 'password\nssn',
		anonymizePaths: '$.user.email\n$.session.token',
		anonymizeMessage: '***',
		pruneKeys: '', prunePaths: '', pruneMessage: '',
		maxStringLength: '', maxSize: '', maxPathMatches: '',
		removeWhitespace: false, truncateMessage: ''
	},
	prune: {
		input: JSON.stringify({
			user: { name: "Bob", role: "admin" },
			debug: { stackTrace: "NullPointerException at line 42",
							 heapDump: "ff d8 ff e0 00 10 ...", internalFlags: 0x1f },
			meta: { requestId: "req-999", source: "internal-api" }
		}, null, 2),
		pruneKeys: 'debug',
		prunePaths: '$.meta.source',
		pruneMessage: '[redacted]',
		anonymizeKeys: '', anonymizePaths: '', anonymizeMessage: '',
		maxStringLength: '', maxSize: '', maxPathMatches: '',
		removeWhitespace: false, truncateMessage: ''
	},
	limits: {
		input: JSON.stringify({
			title: "Short title",
			body: "Lorem ipsum dolor sit amet, consectetur adipiscing elit. Sed do eiusmod tempor incididunt ut labore et dolore magna aliqua. Ut enim ad minim "
					+ "veniam, quis nostrud exercitation ullamco laboris.",
			notes: "Duis aute irure dolor in reprehenderit in voluptate velit esse cillum dolore eu fugiat nulla pariatur.",
			tags: ["alpha", "beta", "gamma", "delta", "epsilon"]
		}, null, 2),
		maxStringLength: '60',
		truncateMessage: '… + ',
		maxSize: '250', maxPathMatches: '',
		anonymizeKeys: '', anonymizePaths: '', anonymizeMessage: '',
		pruneKeys: '', prunePaths: '', pruneMessage: '',
		removeWhitespace: false
	},
	options: {
		input: JSON.stringify({
			type: "event", timestamp: "2025-01-01T12:00:00Z",
			payload: { action: "login", userId: 42, success: true, roles: ["user", "admin"] }
		}, null, 2),
		removeWhitespace: true,
		anonymizeKeys: '', anonymizePaths: '', anonymizeMessage: '',
		pruneKeys: '', prunePaths: '', pruneMessage: '',
		maxStringLength: '', maxSize: '', maxPathMatches: '', truncateMessage: ''
	}
};

function loadSectionExample(section) {
	var ex = sectionExamples[section];
	if (!ex) return;
	setVal('inputJson',        ex.input);
	setVal('anonymizeKeys',    ex.anonymizeKeys);
	setVal('anonymizePaths',   ex.anonymizePaths);
	setVal('anonymizeMessage', ex.anonymizeMessage);
	setVal('pruneKeys',        ex.pruneKeys);
	setVal('prunePaths',       ex.prunePaths);
	setVal('pruneMessage',     ex.pruneMessage);
	setVal('maxStringLength',  ex.maxStringLength);
	setVal('maxSize',          ex.maxSize);
	setVal('maxPathMatches',   ex.maxPathMatches);
	setVal('truncateMessage',  ex.truncateMessage);
	setChk('removeWhitespace', ex.removeWhitespace);
	document.getElementById('inputSizer').textContent = ex.input + '\n';
	updateInputCount();
	updateInputHighlight();
	validateInputJson();
	updateFilterImpl();
	if (document.getElementById('liveFilter').checked) {
		runFilter();
	} else {
		document.getElementById('outputJson').value         = '';
		document.getElementById('status').textContent       = '';
		document.getElementById('filterTiming').textContent = '';
		document.getElementById('outputJson').className     = 'code-input';
		updateOutputCount(-1, -1, -1);
	}
	saveSettings();
}

/* ── Ctrl+Enter shortcut ──────────────────────────────────── */
document.addEventListener('keydown', function(e) {
	if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) runFilter();
});

/* ── Shared context-menu helpers ──────────────────────────── */
function hideAllContextMenus() {
	['inputCtxMenu', 'outputCtxMenu'].forEach(function(id) {
		var el = document.getElementById(id);
		if (el) el.classList.remove('visible');
	});
}

/* ── Input context menu (right-click) ─────────────────────── */
function setupInputContextMenu() {
	var ctxMenu     = document.getElementById('inputCtxMenu');
	var setTarget   = setupFilterMenuActions('ctxInput');
	var fileInput   = document.getElementById('fileInput');
	var urlDialog   = document.getElementById('urlDialog');
	var urlInput    = document.getElementById('urlDialogInput');
	var urlError    = document.getElementById('urlDialogError');
	var urlFetchBtn = document.getElementById('urlFetchBtn');

	function _setInputText(text) {
		var ta = document.getElementById('inputJson');
		ta.value = text;
		document.getElementById('inputSizer').textContent = text + '\n';
		updateInputCount();
		updateInputHighlight();
		validateInputJson();
		if (!text.trim() || document.getElementById('liveFilter').checked) runFilter();
		saveSettings();
	}

	function hideCtxMenu() { hideAllContextMenus(); }

	document.addEventListener('contextmenu', function(e) {
		/* skip if the click is inside the output card */
		var outputCard = document.getElementById('outputJson').closest('.card');
		if ((outputCard && outputCard.contains(e.target)) || e.target.closest('[role="menu"]')) return;
		e.preventDefault();
		hideAllContextMenus();
		setTarget(jsonTokenAtPoint('input', e.clientX, e.clientY), val('inputJson'));
		showContextMenu(ctxMenu, e.clientX, e.clientY);
	});

	document.addEventListener('click', hideCtxMenu);
	document.addEventListener('keydown', function(e) { if (e.key === 'Escape') { hideCtxMenu(); closeUrlDialog(); } });

	/* ── Security: scheme validation for URL fetch ── */

	/* Returns an error string, or null when the URL is acceptable. */
	function _validateFetchUrl(raw) {
		var parsed;
		try { parsed = new URL(raw); } catch (e) { return 'Invalid URL.'; }
		if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
			return 'Only http:// and https:// URLs are allowed.';
		}
		return null;
	}

	/* Allowed content-type prefixes for URL fetch */
	var ALLOWED_CT = ['application/json', 'text/'];

	/* ── Progress bar helpers ── */
	var urlProgress      = document.getElementById('urlProgress');
	var urlProgressBar   = document.getElementById('urlProgressBar');
	var urlProgressBytes = document.getElementById('urlProgressBytes');

	function _fmtBytes(n) {
		if (n < 1024)          return n + '\u202FB';
		if (n < 1024 * 1024)   return (n / 1024).toFixed(1) + '\u202FKB';
		return (n / (1024 * 1024)).toFixed(1) + '\u202FMB';
	}

	function _showProgress(indeterminate) {
		urlProgress.hidden = urlProgressBytes.hidden = false;
		if (indeterminate) {
			urlProgressBar.classList.add('indeterminate');
			urlProgressBar.style.width = '';
		} else {
			urlProgressBar.classList.remove('indeterminate');
			urlProgressBar.style.width = '0%';
		}
		urlProgressBytes.textContent = '';
	}

	function _updateProgress(received, total) {
		if (total) {
			urlProgressBar.style.width = Math.round(received / total * 100) + '%';
			urlProgressBytes.textContent = _fmtBytes(received) + ' / ' + _fmtBytes(total);
		} else {
			urlProgressBytes.textContent = _fmtBytes(received) + ' received';
		}
	}

	function _hideProgress() {
		urlProgress.hidden = urlProgressBytes.hidden = true;
		urlProgressBar.classList.remove('indeterminate');
		urlProgressBar.style.width = '0%';
	}

	/* Active fetch controller — null when idle */
	var _fetchController = null;

	/* ── Load from file ── */
	document.getElementById('ctxLoadFile').addEventListener('click', function() {
		hideCtxMenu();
		fileInput.value = '';
		fileInput.click();
	});

	fileInput.addEventListener('change', function() {
		var file = fileInput.files[0];
		if (!file) return;
		var reader = new FileReader();
		reader.onload  = function(ev) { _setInputText(ev.target.result); };
		reader.onerror = function()   { alert('Could not read the selected file.'); };
		reader.readAsText(file);
	});

	/* ── Load from URL ── */
	document.getElementById('ctxLoadUrl').addEventListener('click', function() {
		hideCtxMenu();
		urlInput.value           = '';
		urlError.textContent     = '';
		urlFetchBtn.disabled     = false;
		urlFetchBtn.textContent  = 'Load';
		_hideProgress();
		urlDialog.classList.add('visible');
		urlInput.focus();
	});

	function closeUrlDialog() {
		if (_fetchController) { _fetchController.abort(); _fetchController = null; }
		urlDialog.classList.remove('visible');
		urlError.textContent = '';
		_hideProgress();
	}

	document.getElementById('urlCancelBtn').addEventListener('click', closeUrlDialog);

	urlDialog.addEventListener('click', function(e) {
		if (e.target === urlDialog) closeUrlDialog();
	});

	urlInput.addEventListener('keydown', function(e) {
		if (e.key === 'Enter')  urlFetchBtn.click();
		if (e.key === 'Escape') closeUrlDialog();
	});

	urlFetchBtn.addEventListener('click', function() {
		var url = urlInput.value.trim();
		if (!url) { urlError.textContent = 'Please enter a URL.'; return; }

		var validationError = _validateFetchUrl(url);
		if (validationError) { urlError.textContent = validationError; return; }

		urlError.textContent   = '';
		urlFetchBtn.disabled   = true;
		urlFetchBtn.textContent = 'Loading\u2026';
		urlInput.disabled      = true;

		_fetchController = new AbortController();
		var signal = _fetchController.signal;

		fetch(url, { signal: signal })
			.then(function(res) {
				if (!res.ok) throw new Error('HTTP ' + res.status);
				/* Validate content-type; treat a missing header as acceptable */
				var ct = (res.headers.get('content-type') || '').toLowerCase().split(';')[0].trim();
				if (ct) {
					var ok = ALLOWED_CT.some(function(prefix) { return ct.indexOf(prefix) === 0; });
					if (!ok) throw new Error('Unexpected content type \u201C' + ct + '\u201D');
				}
				/* Stream the body and track progress */
				var total    = parseInt(res.headers.get('content-length') || '0', 10);
				var reader   = res.body.getReader();
				var chunks   = [];
				var received = 0;
				_showProgress(!total);
				function pump() {
					return reader.read().then(function(chunk) {
						if (chunk.done) return;
						received += chunk.value.length;
						chunks.push(chunk.value);
						_updateProgress(received, total);
						return pump();
					});
				}
				return pump().then(function() {
					var buf = new Uint8Array(received), off = 0;
					for (var i = 0; i < chunks.length; i++) { buf.set(chunks[i], off); off += chunks[i].length; }
					return new TextDecoder().decode(buf);
				});
			})
			.then(function(text) {
				_fetchController = null;
				closeUrlDialog();
				_setInputText(text);
			})
			.catch(function(err) {
				_fetchController = null;
				_hideProgress();
				/* AbortError means the user cancelled — dialog already closed */
				if (err.name !== 'AbortError') {
					urlError.textContent = 'Failed: ' + err.message;
				}
			})
			.finally(function() {
				urlFetchBtn.disabled    = false;
				urlFetchBtn.textContent = 'Load';
				urlInput.disabled       = false;
			});
	});

	/* ── Clear all inputs & filters ── */
	document.getElementById('ctxClearAll').addEventListener('click', function() {
		hideCtxMenu();
		_setInputText('');
		['anonymizeKeys', 'anonymizePaths', 'pruneKeys', 'prunePaths',
		 'anonymizeMessage', 'pruneMessage', 'truncateMessage',
		 'maxStringLength', 'maxSize', 'maxPathMatches'].forEach(function(id) {
			document.getElementById(id).value = '';
		});
		setChk('removeWhitespace', false);
		updateFilterImpl();
		saveSettings();
	});
}

/* ── JSON field filter context-menu actions ──────────────── */
/* Resolve a token in the displayed JSON. Arrays are transparent to the filter.
 * Scan tokens rather than searching field names: keys and values can repeat. */
function jsonPathAtOffset(text, offset) {
	try { JSON.parse(text); } catch (e) { return null; }
	var tokens = /"(?:\\.|[^"\\])*"|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?|true|false|null|[{}\[\],:]/g;
	var stack = [], path = [], match;
	while ((match = tokens.exec(text))) {
		var token = match[0], parent = stack[stack.length - 1];
		if (token === '{' || token === '[') {
			stack.push({ path: path, object: token === '{', key: token === '{' });
		} else if (token === '}' || token === ']') {
			path = stack.pop().path;
		} else if (token === ',') {
			path = parent.path;
			parent.key = parent.object;
		} else if (token !== ':') {
			if (parent && parent.key) {
				path = parent.path.concat(JSON.parse(token));
				parent.key = false;
			}
			if (offset >= match.index && offset < tokens.lastIndex) {
				var supported = path.length > 0 && path.every(isSupportedPathKey);
				var key = path.length ? path[path.length - 1] : '';
				return {
					path: supported ? '$.' + path.join('.') : null,
					key: isSupportedPathKey(key) && key.indexOf('|') === -1 ? key : null,
					reason: path.length ? 'This field name cannot be represented by an exact filter path.' :
						'Root values do not have a field path.'
				};
			}
		}
		if (match.index > offset) return null;
	}
	return null;
}

/* Use rendered token rectangles rather than elementFromPoint: the textarea
 * and other overlays can cover the text. Work with highlighting on or off,
 * and preserve the editor's selection and scroll position. */
function jsonTokenAtPoint(editor, x, y) {
	var ta = document.getElementById(editor + 'Json');
	var pre = document.getElementById(editor + 'Highlight');
	var bounds = ta.getBoundingClientRect();
	if (ta.classList.contains('error') || x < bounds.left || x >= bounds.left + ta.clientWidth ||
		y < bounds.top || y >= bounds.top + ta.clientHeight) return null;
	renderStaleHighlight(editor);
	var display = pre.style.display;
	try {
		pre.style.display = 'block';
		pre.scrollLeft = ta.scrollLeft;
		pre.scrollTop = ta.scrollTop;
		var tokens = pre.querySelectorAll('[data-json-offset]');
		for (var i = 0; i < tokens.length; i++) {
			var rects = tokens[i].getClientRects();
			for (var j = 0; j < rects.length; j++) {
				var r = rects[j];
				if (r.top <= y && y < r.bottom && r.left <= x && x < r.right) {
					return jsonPathAtOffset(ta.value, Number(tokens[i].getAttribute('data-json-offset')));
				}
			}
		}
		return null;
	} finally {
		pre.style.display = display;
	}
}

function isSupportedPathKey(key) {
	return key.length > 0 && key === key.trim() && !/[.\/\[\]*\\,\u0000-\u001f]/.test(key);
}

function addFilterRule(field, rule) {
	var rules = field.value.split(/[,\r\n]/).map(function(p) { return p.trim(); });
	if (rules.indexOf(rule) !== -1) return false;
	field.value = field.value.trimEnd() + (field.value.trim() ? '\n' : '') + rule;
	field.dispatchEvent(new Event('input', { bubbles: true }));
	return true;
}

function setupFilterMenuActions(prefix) {
	var pathActions = document.getElementById(prefix + 'PathActions');
	var filterStatus = document.getElementById(prefix + 'FilterStatus');
	var pathLabel = document.getElementById(prefix + 'Path');
	var keyLabel = document.getElementById(prefix + 'Key');
	var selectedTarget = null;
	var actions = [
		['Anonymize', 'anonymizePaths', 'path'],
		['Prune', 'prunePaths', 'path'],
		['AnonymizeKey', 'anonymizeKeys', 'key'],
		['PruneKey', 'pruneKeys', 'key']
	];
	actions.forEach(function(action) {
		document.getElementById(prefix + action[0]).addEventListener('click', function() {
			var rule = selectedTarget && selectedTarget[action[2]];
			if (!rule) return;
			var field = document.getElementById(action[1]);
			addFilterRule(field, rule);
			hideAllContextMenus();
			field.focus();
		});
	});
	return function(target, text) {
		/* Capture the clicked path so a pending live result cannot change it. */
		selectedTarget = target;
		filterStatus.hidden = true;
		if (!target && text.trim()) {
			try { JSON.parse(text); } catch (e) { filterStatus.hidden = false; }
		}
		pathActions.hidden = !target;
		pathLabel.textContent = target ? (target.path || target.reason) : '';
		pathLabel.title = pathLabel.textContent;
		keyLabel.textContent = target ? (target.key ? 'Field name: ' + target.key :
			'No supported field name for an any-depth filter.') : '';
		actions.forEach(function(action) {
			document.getElementById(prefix + action[0]).disabled = !target || !target[action[2]];
		});
	};
}

function showContextMenu(menu, x, y) {
	menu.style.left = x + 'px';
	menu.style.top = y + 'px';
	menu.classList.add('visible');
	var r = menu.getBoundingClientRect();
	menu.style.left = Math.max(0, Math.min(x, window.innerWidth - r.width)) + 'px';
	menu.style.top = Math.max(0, Math.min(y, window.innerHeight - r.height)) + 'px';
}

function setupOutputContextMenu() {
	var outputCard = document.getElementById('outputJson').closest('.card');
	var ctxMenu = document.getElementById('outputCtxMenu');
	var setTarget = setupFilterMenuActions('ctxOutput');

	function hideCtxMenu() { hideAllContextMenus(); }

	outputCard.addEventListener('contextmenu', function(e) {
		e.preventDefault();
		e.stopPropagation();
		hideAllContextMenus();
		setTarget(jsonTokenAtPoint('output', e.clientX, e.clientY), val('outputJson'));
		showContextMenu(ctxMenu, e.clientX, e.clientY);
	});

	/* Dismiss on user scrolling, not delayed scroll events from laying out
	 * hidden highlights or focusing an editor while opening its menu. */
	['wheel', 'touchmove'].forEach(function(type) {
		document.addEventListener(type, function(e) {
			if (!e.target.closest('[role="menu"]')) hideCtxMenu();
		}, { passive: true });
	});
	window.addEventListener('resize', hideCtxMenu);

	document.getElementById('ctxOutputDownload').addEventListener('click', function() {
		hideCtxMenu();
		var text = document.getElementById('outputJson').value;
		if (!text) return;
		var blob = new Blob([text], { type: 'application/json' });
		var url  = URL.createObjectURL(blob);
		var a    = document.createElement('a');
		a.href     = url;
		a.download = 'filtered.json';
		document.body.appendChild(a);
		a.click();
		document.body.removeChild(a);
		URL.revokeObjectURL(url);
	});

	document.getElementById('ctxOutputCopy').addEventListener('click', function() {
		hideCtxMenu();
		var text = document.getElementById('outputJson').value;
		if (!text) return;
		navigator.clipboard.writeText(text).catch(function() {
			/* Fallback for older browsers */
			var ta = document.getElementById('outputJson');
			ta.select();
			document.execCommand('copy');
		});
	});
}

/* ── JSONPath tooltip ─────────────────────────────────────── */
function setupJsonPathTooltip() {
	var tooltip = document.getElementById('jsonpathTooltip');
	['anonymizePaths', 'prunePaths'].forEach(function(id) {
		var el = document.getElementById(id);
		el.addEventListener('mouseenter', function() {
			var rect = el.getBoundingClientRect();
			tooltip.style.left = rect.left + 'px';
			tooltip.style.top  = (rect.bottom + 6) + 'px';
			tooltip.classList.add('visible');
			/* Keep within viewport */
			var tr = tooltip.getBoundingClientRect();
			if (tr.right > window.innerWidth - 8)
				tooltip.style.left = (window.innerWidth - tr.width - 8) + 'px';
			if (tr.bottom > window.innerHeight - 8)
				tooltip.style.top  = (rect.top - tr.height - 6) + 'px';
		});
		el.addEventListener('mouseleave', function() {
			tooltip.classList.remove('visible');
		});
	});
}

/* ── Path helper ──────────────────────────────────────────── */
function collectJsonPaths(root) {
	var paths = new Map();
	(function walk(node, path, supported) {
		if (Array.isArray(node)) {
			node.forEach(function(child) { walk(child, path, supported); });
		} else if (node !== null && typeof node === 'object') {
			Object.keys(node).forEach(function(k) {
				var p = path + '.' + k;
				var supportedPath = supported && isSupportedPathKey(k);
				paths.set(p, supportedPath || paths.get(p) === true);
				walk(node[k], p, supportedPath);
			});
		}
	})(root, '$', true);
	return Array.from(paths.keys()).sort().map(function(path) {
		return { path: path, supported: paths.get(path) };
	});
}

function setupPathHelper() {
	var dialog = document.getElementById('pathDialog');
	var search = document.getElementById('pathSearch');
	var list   = document.getElementById('pathList');
	var status = document.getElementById('pathStatus');
	var paths  = [];
	var MAX_SHOWN = 1000;

	function render() {
		var q = search.value.toLowerCase();
		var hits = q ? paths.filter(function(entry) { return entry.path.toLowerCase().includes(q); }) : paths;
		var shown = hits.slice(0, MAX_SHOWN);
		list.textContent = '';
		var frag = document.createDocumentFragment();
		shown.forEach(function(entry) {
			var li = document.createElement('li');
			var span = document.createElement('span');
			span.className = 'path-text';
			span.textContent = entry.path;
			var actions = document.createElement('div');
			actions.className = 'path-actions';
			[['Copy', ''], ['Anonymize', 'anonymizePaths'], ['Prune', 'prunePaths']].forEach(function(action) {
				var btn = document.createElement('button');
				btn.type = 'button';
				btn.className = 'header-btn';
				btn.textContent = action[0];
				btn.dataset.filterField = action[1];
				if (action[1] && !entry.supported) {
					btn.disabled = true;
					btn.title = 'This path contains a field name the filter cannot match exactly.';
				}
				actions.appendChild(btn);
			});
			li.appendChild(span);
			li.appendChild(actions);
			frag.appendChild(li);
		});
		list.appendChild(frag);
		status.textContent = hits.length + ' of ' + paths.length + ' paths' +
			(hits.length > shown.length ? ' (showing first ' + MAX_SHOWN + ')' : '');
	}

	function close() { dialog.classList.remove('visible'); }

	document.getElementById('pathHelperBtn').addEventListener('click', function() {
		var text = document.getElementById('inputJson').value.trim();
		try {
			paths = text ? collectJsonPaths(JSON.parse(text)) : [];
			status.textContent = '';
		} catch (e) {
			paths = [];
			status.textContent = 'Input is not valid JSON: ' + e.message;
			list.textContent = '';
			search.value = '';
			dialog.classList.add('visible');
			search.focus();
			return;
		}
		search.value = '';
		render();
		dialog.classList.add('visible');
		search.focus();
	});
	search.addEventListener('input', render);
	list.addEventListener('click', function(e) {
		var btn = e.target.closest('button');
		if (!btn) return;
		var path = btn.closest('li').querySelector('.path-text').textContent;
		var fieldId = btn.dataset.filterField;
		if (fieldId) {
			var field = document.getElementById(fieldId);
			var added = addFilterRule(field, path);
			var action = fieldId === 'anonymizePaths' ? 'anonymize' : 'prune';
			status.textContent = added ? 'Added ' + path + ' to ' + action + ' paths.' :
				path + ' is already in ' + action + ' paths.';
			return;
		}
		var done = function() {
			btn.textContent = 'Copied';
			setTimeout(function() { btn.textContent = 'Copy'; }, 1200);
		};
		function copyFallback() {
			var ta = document.createElement('textarea');
			ta.value = path;
			document.body.appendChild(ta);
			ta.select();
			var copied = document.execCommand('copy');
			document.body.removeChild(ta);
			btn.focus();
			if (copied) done();
			else status.textContent = 'Could not copy the path to the clipboard.';
		}
		if (navigator.clipboard && navigator.clipboard.writeText) {
			navigator.clipboard.writeText(path).then(done, copyFallback);
		} else {
			copyFallback();
		}
	});
	document.getElementById('pathCloseBtn').addEventListener('click', close);
	dialog.addEventListener('click', function(e) { if (e.target === dialog) close(); });
	document.addEventListener('keydown', function(e) {
		if (e.key === 'Escape' && dialog.classList.contains('visible')) close();
	});
}

/* ── Init ─────────────────────────────────────────────────── */
(function() {
	if (typeof _teaVMGetFilterClass === 'function' && typeof _teaVMApplyFilter === 'function') {
		document.getElementById('loading').classList.add('hidden');
		loadSettings();
		applyTheme(document.getElementById('darkMode').checked);
		document.getElementById('darkMode').addEventListener('change', function() {
			applyTheme(this.checked);
		});
		setupHighlightToggle();
		setupLiveFilter();
		setupInputContextMenu();
		setupOutputContextMenu();
		setupJsonPathTooltip();
		setupPathHelper();
		setupCodeDialog();
		document.addEventListener('input',  saveSettings);
		document.addEventListener('change', saveSettings);
	} else {
		document.getElementById('loading').innerHTML =
			'<p style="color:#ef4444">⚠ Filter engine failed to load.<br>Check the browser console for details.</p>';
	}
})();
