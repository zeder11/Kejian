// node --test app/src/test/js/jwxt-sync.test.cjs
// Runs the production templates offline. No WebView, school connection or npm dependencies.
const test = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname, '../../main/java/com/zeder11/kejian/sit/SitJsScripts.kt'), 'utf8');
function literal(marker) {
    const start = source.indexOf(marker);
    assert.ok(start >= 0, marker);
    return source.slice(start).split('"""')[1];
}
const helper = literal('val jwxtPagedQueryHelper');
function script(kind, only) {
    const template = kind === 'all' ? literal('fun jwxtQuery(') : literal('fun tableOrApiScript(');
    return template.replace('$jwxtPagedQueryHelper', () => helper)
        .replaceAll('$onlyKey', only).replaceAll('$kind', kind)
        .replace('$showCount', kind === 'grades' ? '300' : '100').replace('$apiPath', '/' + kind);
}
function run(kind, pages, only = '', grid = null) {
    const calls = [];
    return new Promise((resolve, reject) => {
        const guard = setTimeout(() => reject(Error('bridge timeout')), 1500);
        function finish(data) { clearTimeout(guard); resolve({ ...data, calls }); }
        const window = { location: { href:'https://example.invalid/jwglxt/home' }, KeJianBridge: {
            onResult: (k, raw) => finish({value: JSON.parse(raw)}),
            onError: (k, error) => finish({error})
        }};
        const cells = values => values.map(innerText => ({innerText}));
        const table = grid && {
            closest: () => ({querySelectorAll: () => cells(Object.keys(grid))}),
            querySelectorAll: () => [{querySelectorAll: () => cells(Object.values(grid))}]
        };
        const document = { getElementById:id=>id === 'tabGrid' ? table : null, querySelector:()=>null, querySelectorAll:()=>[] };
        async function fetch(url, options) {
            const section = url.includes('kbcx') ? 'schedule' : url.includes('kwgl') ? 'exams' : kind === 'all' ? 'grades' : kind;
            const p = Number(new URLSearchParams(options.body).get('queryModel.currentPage') || 1);
            calls.push(section + p);
            const data = section === 'schedule' ? {kbList:[{}]} : pages[p - 1];
            if (data === 'hang') return new Promise(()=>{});
            if (data === 'offline') throw Error('network');
            const status = typeof data === 'number' ? data : 200;
            return {url, status, ok: status === 200, text:async()=>typeof data === 'string' ? data : JSON.stringify(data)};
        }
        vm.runInNewContext(script(kind, only), {window,document,fetch,clearTimeout,
            setTimeout:(fn,ms)=>setTimeout(fn,ms / 500)});
    });
}
const first = {items:[{id:1},{id:2}], currentPage:'1', totalPage:'2', totalResult:4};
const grid = {'课程名称':'示例', '成绩':'80', '学分':'2'};
for (const [section, count] of [['exams',17], ['grades',28]]) {
    test(section + ' complete two-page list with total expressed in pages', async()=>{
        const pages=[1,2].map(p=>({
            currentPage:p, totalPage:'2', total:'2', totalResult:String(count),
            items:Array.from({length:p===1?15:count-15},(_,i)=>({id:i+15*(p-1)}))
        }));
        for (const mode of [section, 'all']) {
            const {value,calls}=await run(mode,pages,section);
            const data=mode==='all'?JSON.parse(value[section].raw):value;
            assert.deepEqual(calls,[section+'1',section+'2']);
            assert.equal(data.items.length,count);
            assert.equal(data.currentPage,2);
            assert.ok(!data.kejianPartial);
        }
    });
}
test('page count is not a row count without totalResult, and an actual shortfall still matters',async()=>{
    const pages=[{items:[{id:1},{id:2}],total:2,totalPage:2},{items:[{id:3}],currentPage:2}];
    const {value}=await run('grades',pages);
    assert.equal(value.items.length,3);
    assert.ok(!value.kejianPartial);
    const short=await run('grades',[{...pages[0],totalResult:4},pages[1]]);
    assert.equal(short.value.kejianPartial,true);
});
test('page metadata cannot hide a lost page, a repeated row, or changing totals',async()=>{
    const p1={...first,total:2};
    for (const next of [503,{items:[{id:3},{id:4}],currentPage:1},
        {items:[{id:3},{id:4}],totalResult:3},{items:[{id:2},{id:3},{id:4}]}]) {
        const result=await run('exams',[p1,next]);
        assert.equal(result.value.kejianPartial,true);
    }
});
test('matching DOM fallback is partial and never masks a 403 or a wrong page',async()=>{
    const fallback = await run('grades',[500],'',grid);
    assert.equal(fallback.value.kejianDom,true);
    assert.equal(fallback.value.kejianPartial,true);
    assert.deepEqual(fallback.value.items,[grid]);
    assert.match((await run('grades',[403],'',grid)).error,/JWXT_AUTH_EXPIRED/);
    assert.match((await run('grades',[{items:[{}],currentPage:2}],'',grid)).error,/页码/);
    assert.match((await run('exams',[500],'',grid)).error,/HTTP 500/);
});
test('contradictory counters do not silently shrink the list',async()=>{
    const r = await run('exams',[{items:[{id:1}],totalResult:'1',totalCount:2},{items:[{id:2}],currentPage:2}]);
    assert.equal(r.value.items.length,2);
    assert.equal(r.value.kejianPartial,true);
});
test('zero metadata and no page hints yield one request',async()=>{
    const r = await run('grades',[{data:[],totalResult:'0',totalPage:0,currentPage:0}]);
    assert.deepEqual(r.calls,['grades1']);
    assert.deepEqual(r.value.data,[]);
    assert.ok(!r.value.kejianPartial);
});
test('an empty page with a positive count is not an empty transcript',async()=>{
    const r = await run('grades',[{data:[],totalCount:2}]);
    assert.equal(r.value.kejianPartial,true);
});
test('wrong first page is rejected even without counts or with an empty list', async()=>{
    for(const items of [[], first.items]) {
        const r = await run('exams',[{items,currentPage:'2',totalPage:2}]);
        assert.match(r.error,/页码/);
        assert.equal(r.calls.length,1);
    }
});
test('items + data, 15 + 3 and a numeric string total',async()=>{
    const r=await run('grades',[{items:Array.from({length:15},(_,id)=>({id})),totalResult:0,totalCount:'18'},
        {data:[{id:15},{id:16},{id:17}],currentPage:2}]);
    assert.equal(r.value.items.length,18);
    assert.ok(!r.value.kejianPartial);
    assert.deepEqual(r.calls,['grades1','grades2']);
});
for (const fault of [401,403,500,'offline','hang','<html>登录超时</html>',{items:[{id:3}],currentPage:1},
        {items:[{id:2},{id:1}]}]) {
    test('keep accepted page after '+JSON.stringify(fault),async()=>{
        const {value}=await run('exams',[first,fault]);
        assert.equal(value.currentPage,1);
        assert.deepEqual(value.items,first.items);
        assert.equal(value.kejianPartial,true);
    });
}
test('overlap counts returned rows separately from accepted rows',async()=>{
    const {value}=await run('grades',[first,{items:[{id:2},{id:3}]}]);
    assert.equal(value.kejianReceived,4);
    assert.equal(value.items.length,3);
    assert.equal(value.kejianPartial,true);
});
test('ten page limit',async()=>{
    const r=await run('exams',Array.from({length:15},(_,id)=>({data:[{id}],totalPage:15})));
    assert.equal(r.calls.length,10);
    assert.equal(r.value.kejianPartial,true);
});
test('first-page auth errors reach the bridge',async()=>{
    for(const fault of [403,'<html>登录超时</html>'])
        assert.match((await run('grades',[fault])).error,/JWXT_AUTH_EXPIRED/);
});
test('one failed section does not defeat the successful sections',async()=>{
    const {value}=await run('all',[{currentPage:2,items:[{}]}]);
    assert.equal(value.schedule.ok,true);
    assert.equal(value.grades.ok,false);
    assert.match(value.exams.error,/页码/);
});
for(const section of ['grades','exams','schedule']) {
    test('retry only '+section,async()=>{
        const r=await run('all',[{items:[]}],section);
        assert.deepEqual(r.calls,[section+'1']);
        assert.equal(r.value[section].ok,true);
        assert.deepEqual(Object.keys(r.value).filter(k=>['exams','grades','schedule'].includes(k)),[section]);
    });
}
