const assert = require('node:assert/strict');
const { existsSync, readFileSync } = require('node:fs');
const path = require('node:path');
const { test } = require('node:test');
const vm = require('node:vm');

const scripts = path.join(__dirname, '../../main/webapp/js');
const bundle = path.join(__dirname, '../../../target/teavm-js/app.js');

function page(overrides = {}) {
	const elements = {};
	function getElementById(id) {
		return elements[id] ||= {
			value: '', checked: false, classList: { add() {}, remove() {}, toggle() {} }
		};
	}
	const context = vm.createContext({
		window: {}, document: { getElementById, addEventListener() {} },
		localStorage: {
			getItem(key) { return this[key]; },
			setItem(key, value) { this[key] = value; }
		},
		getFilterClass() {}, applyFilter() {},
		performance, setTimeout, clearTimeout, ...overrides
	});
	const source = readFileSync(path.join(scripts, 'ui.js'), 'utf8');
	vm.runInContext(source.split('/* ── Init ')[0], context);
	return { context, getElementById };
}

test('only settings persist, even when migrating stored input', () => {
	const { context, getElementById } = page();
	const storage = context.localStorage;
	storage.jlf_v1 = JSON.stringify({ inputJson: 'old input', anonymizeKeys: 'key' });
	assert.equal(context.loadSettings(), true);
	assert.equal(getElementById('inputJson').value, '');
	assert.equal(getElementById('anonymizeKeys').value, 'key');
	assert.deepEqual(JSON.parse(storage.jlf_v1), { anonymizeKeys: 'key' });
	getElementById('inputJson').value = 'new input';
	context.saveSettings();
	assert.equal('inputJson' in JSON.parse(storage.jlf_v1), false);
});

test('clear discards queued work and ignores late results from the old worker', () => {
	class Worker {
		postMessage(job) { this.job = job; }
		terminate() { this.terminated = true; }
	}
	const { context, getElementById } = page({ Worker });
	const old = context._filterWorker;
	const input = getElementById('inputJson');
	input.value = '\uFEFF{"x":1}';
	context.runFilter();
	assert.equal(old.job.input, '{"x":1}');
	input.value = '{"x":2}';
	context.runFilter();
	input.value = '';
	context.runFilter();
	assert.equal(old.terminated, true);
	assert.equal(context._pendingJob, null);
	old.onmessage({ data: { result: old.job.input } });
	assert.equal(getElementById('outputJson').value, '');
	input.value = '{}';
	context.runFilter();
	context._filterWorker.onmessage({ data: { result: '{}', inputLen: 2, filteredLen: 2 } });
	assert.equal(getElementById('outputJson').value, '{}');
});

// Build the TeaVM bundle with mvn -Pwebapp -pl webapp/teavm -am package.
test('both display paths preserve exact JSON tokens and mask a BOM-prefixed document',
	{ skip: !existsSync(bundle) && 'build the TeaVM bundle first' }, () => {
		const engine = vm.createContext({ performance });
		vm.runInContext(readFileSync(bundle, 'utf8'), engine);
		const { context, getElementById } = page(engine);
		getElementById('inputJson').value = '\uFEFF{"id":9007199254740993,"id":1e400,"x":42}';
		getElementById('anonymizeKeys').value = 'x';
		getElementById('prettyPrint').checked = true;
		getElementById('indentStyle').value = 'tab';
		context.runFilter();
		const expected = '{\n\t"id": 9007199254740993,\n\t"id": 1e400,\n\t"x": "*"\n}';
		assert.equal(getElementById('outputJson').value, expected);

		let response;
		engine.importScripts = () => {};
		engine.self = { postMessage(data) { response = data; } };
		vm.runInContext(readFileSync(path.join(scripts, 'worker.js'), 'utf8'), engine);
		engine.self.onmessage({ data: context._collectArgs() });
		assert.equal(response.result, expected);
		assert.equal(response.filteredLen, '{"id":9007199254740993,"id":1e400,"x":"*"}'.length);
	});

test('a digit as indent style is the number of spaces per level, anything else is two spaces',
	{ skip: !existsSync(bundle) && 'build the TeaVM bundle first' }, () => {
		const engine = vm.createContext({ performance });
		vm.runInContext(readFileSync(bundle, 'utf8'), engine);
		for (const [style, count] of [['0', 0], ['1', 1], ['2', 2], ['3', 3], ['4', 4], ['9', 9], ['', 2], ['10', 2], ['x', 2]]) {
			const indent = ' '.repeat(count);
			assert.equal(engine.prettyPrintJson('{"a":{"b":1}}', style),
				'{\n' + indent + '"a": {\n' + indent + indent + '"b": 1\n' + indent + '}\n}', 'style ' + JSON.stringify(style));
		}
	});
