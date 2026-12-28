const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { test } = require('node:test');
const vm = require('node:vm');
const path = require('node:path');

// Load the pure UI helpers without starting the browser application.
const source = readFileSync(path.join(__dirname, '../../main/webapp/js/ui.js'), 'utf8');
const context = vm.createContext({});
for (const name of ['jsonPathAtOffset', 'isSupportedPathKey', 'highlightJSON', 'buildFilterCode']) {
	const start = source.indexOf('function ' + name + '(');
	vm.runInContext(source.slice(start, source.indexOf('\n}', start) + 2), context);
}
const { jsonPathAtOffset, highlightJSON, buildFilterCode } = context;

test('field names and scalar values resolve to their full path, even when repeated', () => {
	const json = '{"email":"same","user":{"email":"same","enabled":true,"count":-1.2e+3,"empty":null}}';
	for (const token of ['"email"', '"same"']) {
		assert.equal(jsonPathAtOffset(json, json.indexOf(token)).path, '$.email');
		assert.equal(jsonPathAtOffset(json, json.lastIndexOf(token)).path, '$.user.email');
	}
	for (const [token, field] of [['true', 'enabled'], ['-1.2e+3', 'count'], ['null', 'empty']]) {
		assert.equal(jsonPathAtOffset(json, json.indexOf(token)).path, '$.user.' + field);
	}
	assert.equal(jsonPathAtOffset(json, json.indexOf('"user"')).path, '$.user');
});

test('arrays are transparent and sibling paths are restored after nested containers', () => {
	const json = '{"items":[[{"email":"first"}],{"email":"second"}],"tags":["one","two"],"after":false}';
	for (const token of ['"first"', '"second"']) {
		assert.equal(jsonPathAtOffset(json, json.indexOf(token)).path, '$.items.email');
	}
	assert.equal(jsonPathAtOffset(json, json.indexOf('"two"')).path, '$.tags');
	assert.equal(jsonPathAtOffset(json, json.indexOf('false')).path, '$.after');
	assert.equal(jsonPathAtOffset('[{"id":42}]', 7).path, '$.id');
});

test('any-depth actions use only the field name, including inside arrays', () => {
	const json = '{"email":"root","items":[{"email":"nested"}],"tags":["value"]}';
	for (const token of ['"root"', '"nested"']) {
		assert.equal(jsonPathAtOffset(json, json.indexOf(token)).key, 'email');
	}
	assert.equal(jsonPathAtOffset(json, json.indexOf('"value"')).key, 'tags');
	const unsupportedParent = '{"a.b":{"email":42}}';
	const target = jsonPathAtOffset(unsupportedParent, unsupportedParent.indexOf('42'));
	assert.equal(target.path, null);
	assert.equal(target.key, 'email');
	assert.equal(jsonPathAtOffset('{"a|b":42}', 7).key, null);
	assert.equal(jsonPathAtOffset('{"a|b":42}', 7).path, null);
	assert.equal(jsonPathAtOffset('42', 0).key, null);
});

test('formatting, HTML characters and escaped string values do not change paths', () => {
	const json = JSON.stringify({ customer: { note: '<tag> & "quoted" \\ text', active: false } }, null, '\t');
	assert.equal(jsonPathAtOffset(json, json.indexOf('<tag>')).path, '$.customer.note');
	assert.equal(jsonPathAtOffset(json, json.indexOf('false')).path, '$.customer.active');
	const html = highlightJSON(json);
	assert.ok(!html.includes('<tag>'));
	assert.ok(html.includes('&lt;tag&gt; &amp;'));
	assert.ok(html.includes('data-json-offset="' + json.indexOf('false') + '">false</span>'));
});

test('escaped keys resolve to the decoded full path and field name', () => {
	for (const [json, key] of [['{"\\u0061":42}', 'a'], ['{"a\\"b":42}', 'a"b']]) {
		for (const offset of [1, json.indexOf('42')]) {
			const target = jsonPathAtOffset(json, offset);
			assert.equal(target.path, '$.' + key);
			assert.equal(target.key, key);
		}
	}
});

test('unrepresentable field names never become broader or invalid filter rules', () => {
	for (const key of ['', '*', 'a.b', 'a/b', 'a[b]', 'a,b', ' leading', 'trailing ', 'a\\b', 'a\nb']) {
		const json = JSON.stringify({ [key]: { child: 42 } });
		assert.equal(jsonPathAtOffset(json, json.indexOf('42')).path, null, key);
	}
	const escapedKey = '{"a\\u002eb":42}';
	assert.equal(jsonPathAtOffset(escapedKey, escapedKey.indexOf('42')).path, null);
});

test('a configured match limit can only be exported with the Core builder', () => {
	const settings = { anonymizeKeys: 'email', pruneKeys: '', anonymizePaths: '', prunePaths: '', maxPathMatches: 1 };
	for (const language of ['java', 'kotlin']) {
		assert.match(buildFilterCode(settings, 'core', language), /\.withMaxPathMatches\(1\)/);
		assert.throws(() => buildFilterCode(settings, 'jackson', language), /Jackson does not support Max path matches/);
		assert.doesNotMatch(buildFilterCode({ ...settings, maxPathMatches: -1 }, 'jackson', language), /withMaxPathMatches/);
	}
});

test('a max size which Apply rejects cannot be exported', () => {
	const settings = { anonymizeKeys: 'email', pruneKeys: '', anonymizePaths: '', prunePaths: '' };
	for (const language of ['java', 'kotlin']) {
		for (const maxSize of [0, 1, -5]) {
			assert.throws(() => buildFilterCode({ ...settings, maxSize }, 'core', language), /Max size must be at least 2/);
		}
		assert.match(buildFilterCode({ ...settings, maxSize: 2 }, 'core', language), /\.withMaxSize\(2\)/);
		assert.doesNotMatch(buildFilterCode({ ...settings, maxSize: -1 }, 'core', language), /withMaxSize/);
	}
});

test('punctuation, whitespace, errors and invalid output do not offer path actions', () => {
	for (const json of ['', 'Error: invalid JSON', '{"a":', '{"a":true} trailing']) {
		assert.equal(jsonPathAtOffset(json, 1), null);
	}
	const json = '{ "a": 42 }';
	for (const offset of [0, 1, 5, 6, 9, 10]) {
		assert.equal(jsonPathAtOffset(json, offset), null);
	}
	assert.equal(jsonPathAtOffset('42', 0).path, null);
	assert.equal(jsonPathAtOffset('[true]', 1).path, null);
});
