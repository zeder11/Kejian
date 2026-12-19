// node --test app/src/test/js/second-class-webview.test.cjs
// Fake clock + synthetic same-origin documents. No WebView or network access.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname, '../../main/java/com/zeder11/kejian/sit/SitJsScripts.kt'), 'utf8');
const literal = name => source.split('val ' + name)[1].split('"""')[1];
const bridgeScript = name => literal(name)
    .replace('$secondClassStudentIdExtractor', () => literal('secondClassStudentIdExtractor'))
    .replace('$secondClassActivityCompleteness', () => literal('secondClassActivityCompleteness'))
    .replaceAll("$" + "{'$'}", '$');
const script = bridgeScript('fetchSecondClassAllAsync');
const origin = 'https://xg.sit.edu.cn';
const student = '学号：00000001\n';
const summary = student + '第二课堂得分\n学分：2.00';
const empty = student + '暂无数据';
const activity = id => '活动名称：讲座' + id + '\n活动编号：' + id + '\n创建时间：2026-01-01\n';
const record = id => '活动名称：活动' + id + '\n记录编号：' + id + '\n认定学分：1\n创建时间：2026-01-01\n';
const page = (ids, end = true, total = 2) => student + ids.map(record).join('') +
    '共 ' + total + ' 条\n' + (end ? '没有更多' : '下一页');

function wrapped(body) {
    const template = source.split('fun withOriginCheckedMessage(')[1].split('"""')[1];
    return template.replaceAll('$marker', 'run-1').replaceAll('$requestId', 'private-1')
        .replace(/\$\{script\.replace\([^\n]+\}/, () => body.replaceAll('window.KeJianBridge', 'syncReply'));
}

function run({offline = false, docs = [summary, empty, empty], switchOfflineAt = -1, observeRecords} = {}) {
    let elapsed = 0;
    const routes = [];
    const navigator = {onLine: !offline};
    const fakeDoc = (pathname, body) => {
        let index = 0;
        const pages = Array.isArray(body) ? body : [body];
        return {
            location: {origin, pathname}, readyState: 'complete',
            body: {get innerText() { return typeof body === 'function' ? body(elapsed) : pages[index]; }},
            querySelector(selector) {
                if (selector !== '.btn-next' || !this.body.innerText.includes('下一页')) return null;
                return {click() { if (index + 1 < pages.length) index++; }};
            },
            querySelectorAll: () => []
        };
    };
    return new Promise((resolve, reject) => {
        const document = fakeDoc('/home', '');
        document.body.appendChild = node => {node.parentNode = {removeChild: () => {node.parentNode = null;}};};
        document.createElement = () => ({
            style: {}, dataset: {}, contentDocument: null,
            set src(url) {
                assert.equal(this.id, 'kj-xg-run-1');
                const pathname = new URL(url).pathname;
                const target = docs[routes.length];
                routes.push(pathname);
                if (target === 'network' || target === 'login') {
                    this.dataset.kjFailure = target;
                } else if (target !== 'timeout') {
                    this.contentDocument = fakeDoc(pathname, target);
                }
            }
        });
        const window = {location: {origin}, KeJianPortalSync: {postMessage(raw) {
            const {kind, requestId, payload, isError} = JSON.parse(raw);
            assert.equal(requestId, 'private-1');
            resolve({kind, elapsed, routes, error:isError ? payload : undefined,
                data:isError ? undefined : JSON.parse(payload)});
        }}};
        // Observe the private pagination result without publishing it to the normal result channel.
        const body = observeRecords ? script.replace('async function collectAllRecords(', `
            async function collectAllRecords(doc, deadline) {
                const rows = await readPages(doc, deadline);
                observeRecords(JSON.stringify(rows));
                return rows;
            }
            async function readPages(`) : script;
        vm.runInNewContext(wrapped(body), {
            document, window, navigator, observeRecords,
            Date: {now: () => elapsed},
            setTimeout(fn, ms) {
                elapsed += ms;
                if (switchOfflineAt >= 0 && elapsed >= switchOfflineAt) navigator.onLine = false;
                if (elapsed > 65000) reject(Error('deadline exceeded'));
                else queueMicrotask(fn);
            }
        });
    });
}

test('offline or known frame transport failure exits before the three independent waits', async () => {
    for (const opts of [{offline:true}, {docs:['network']}, {docs:['timeout'],switchOfflineAt:600}]) {
        const res = await run(opts);
        assert.equal(res.kind, 'second_class_all');
        assert.match(res.error, /^XG_NETWORK_ERROR:/);
        assert.ok(res.elapsed <= 900);
        assert.ok(res.routes.length <= 1);
    }
});
test('expired frame login is separate from connection failure', async () => {
    const res = await run({docs:['login']});
    assert.match(res.error, /^XG_AUTH_EXPIRED:/);
    assert.equal(res.routes.length, 1);
});
test('one slow or failed route keeps other successful sections', async () => {
    const slow = await run({docs:[summary,'timeout',empty]});
    assert.ok(slow.elapsed >= 9000);
    assert.equal(slow.data.summary.fields['学分'], '2.00');
    assert.equal(slow.data.records.status, 'FAILED');
    assert.equal(slow.data.activities.status, 'COMPLETE');
    const failed = await run({docs:[summary, 'network']});
    assert.equal(failed.data.summary.fields['学分'], '2.00');
    assert.equal(failed.data.records.status, 'FAILED');
    assert.equal(failed.data.activities.status, 'FAILED');
    assert.ok(failed.elapsed < 2000);
});
test('empty, reordered and repeated pages keep distinct ids and flag missing rows', async () => {
    const none = await run();
    assert.deepEqual(none.data.records.items, []);
    assert.equal(none.data.activities.status, 'COMPLETE');
    const reordered = await run({docs:[summary,[page([2],false),page([1])],empty]});
    assert.deepEqual(reordered.data.records.items.map(r => r['记录编号']), ['2','1']);
    assert.equal(reordered.data.records.status, 'COMPLETE');
    const duplicate = await run({docs:[summary,[page([1],false),page([1])],empty]});
    assert.deepEqual(duplicate.data.records.items.map(r => r['记录编号']), ['1']);
    assert.equal(duplicate.data.records.status, 'PARTIAL');
});
test('account change during pagination discards mixed records', async () => {
    const docs = [summary,[page([1],false),page([2]).replace('00000001','00000002')], activity(2)];
    let records;
    await run({docs, observeRecords: raw => { records = JSON.parse(raw); }});
    assert.deepEqual(records.items, []);
    assert.equal(records.status, 'FAILED');
    const res = await run({docs});
    assert.equal(res.kind, 'second_class_all');
    assert.equal(res.data, undefined);
    assert.match(res.error, /学号变化.*取消.*同步/);
    assert.deepEqual(res.routes, ['/dektxf/xfqktj','/apply-manage/xsrd']);
});

test('the activity header cannot authorize an empty replacement while rows are rendering', async () => {
    const header = student + '活动名称\n';
    const delayed = await run({docs:[summary, empty, ms => ms < 2350 ? header : student + activity(31)]});
    assert.equal(delayed.data.activities.status, 'COMPLETE');
    assert.deepEqual(delayed.data.activities.items.map(a => a['活动编号']), ['31']);
    for (const text of [header, header + '加载中…', header + '没有更多', header + '暂无数据\n加载中…',
        header + '提示： 共 0 条是示例', '活动名称：\n数据加载中…']) {
        const res = await run({docs:[summary, empty, text]});
        assert.equal(res.data.activities.status, 'FAILED', text);
        assert.deepEqual(res.data.activities.items, []);
        assert.equal(res.data.summary.fields['学分'], '2.00');
        assert.equal(res.data.records.status, 'COMPLETE');
    }
});

test('only confirmed empty activities count as empty, totals and pagination block partial replacements', async () => {
    for (const proof of ['暂无数据', '暂无记录', '共 0 条', '活动名称：\n共 0 条']) {
        const res = await run({docs:[summary, empty, student + proof]});
        assert.equal(res.data.activities.status, 'COMPLETE', proof);
        assert.deepEqual(res.data.activities.items, []);
    }
    for (const [suffix, status] of [
        ['', 'COMPLETE'], ['共 1 条', 'COMPLETE'], ['共 2 条', 'PARTIAL'],
        ['共0条', 'PARTIAL'], ['下一页', 'PARTIAL'], ['活动信息\n共 2 条', 'COMPLETE'],
        ['暂无数据', 'PARTIAL'], ['加载中…', 'PARTIAL']
    ]) {
        const res = await run({docs:[summary, empty, student + activity(31) + suffix]});
        assert.equal(res.data.activities.status, status, suffix);
        assert.deepEqual(res.data.activities.items.map(a => a['活动编号']), ['31']);
    }
    const missing = await run({docs:[summary, empty, student + '暂无数据\n共 2 条']});
    assert.equal(missing.data.activities.status, 'FAILED');
    assert.deepEqual(missing.data.activities.items, []);
    const wrappedName = await run({docs:[summary, empty, student + '活动名称：\n课程讲座\n共1条']});
    assert.equal(wrappedName.data.activities.status, 'COMPLETE');
    assert.equal(wrappedName.data.activities.items[0]['活动名称'], '课程讲座');
});

test('manual activity reads reject an unconfirmed empty list and flag an incomplete total', () => {
    function read(text) {
        const location = {origin, pathname: '/apply-manage/group/xshd'};
        const replies = [];
        const window = {location, KeJianPortalSync: {postMessage: raw => replies.push(JSON.parse(raw))}};
        vm.runInNewContext(wrapped(bridgeScript('fetchAppliedActivitiesAsync')), {
            window, document: {location, body: {innerText: student + text}}
        });
        assert.equal(replies.length, 1);
        assert.equal(replies[0].kind, 'campus_activities');
        assert.equal(replies[0].requestId, 'private-1');
        return replies[0];
    }
    assert.equal(read('活动名称').isError, true);
    assert.deepEqual(JSON.parse(read('暂无数据').payload).items, []);
    assert.equal(JSON.parse(read(activity(45)).payload).status, 'COMPLETE');
    assert.equal(JSON.parse(read(activity(45) + '共 2 条').payload).status, 'PARTIAL');
});

test('cancellation blocks pagination and ignores the late callback without changing page fetch', async () => {
    const calls = [];
    const replies = [];
    const window = {fetch: async url => calls.push(url), KeJianPortalSync: {postMessage: raw => replies.push(raw)}};
    const browserFetch = window.fetch;
    const pagedRead = "fetch('/first').then(function(){ return fetch('/second'); }).catch(function(){ " +
        "window.KeJianBridge.onError('grades', 'late'); });";
    vm.runInNewContext(wrapped(pagedRead), {window});
    assert.equal(window.__kejianSyncMarker, 'run-1');
    const cancel = source.split('fun cancelPendingScript(')[1].split('"')[1].replace('$marker', 'run-1');
    vm.runInNewContext(cancel, {window});
    await new Promise(resolve => setImmediate(resolve));
    assert.deepEqual(calls, ['/first']);
    assert.deepEqual(replies, []);
    assert.equal(window.fetch, browserFetch);
});
