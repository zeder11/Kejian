// Offline test of the web e-card bridge. No school connection or persistent browser data.
const test = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const src = fs.readFileSync(path.join(__dirname, '../../main/java/com/zeder11/kejian/sit/SitJsScripts.kt'), 'utf8');
const script = src.split('fun fetchEcardDataAsync(')[1].split('"""')[1].replaceAll('$bridgeKind', 'ecard');

async function invoke(account, pages, room = null) {
    const location = { origin: 'https://ecard.sit.edu.cn', href: 'https://ecard.sit.edu.cn/elec' };
    const document = {cookie:'accessToken=synthetic', body:{innerText:''},
        querySelector: () => ({innerText:'20.00'}),
        querySelectorAll: key => key === 'input' ? ['A101','11.2'].map(value => ({readOnly:true,value})) : []};
    const localStorage = {getItem: k => k === 'isBindEleroom' ? '{"elcsysid":"101"}' : 'A101'};
    const fetch = async (url, options) => {
        const data = url.endsWith('accountinfo') ? account : url.endsWith('queryroominfo') ? room
            : pages[JSON.parse(options.body).pageno - 1];
        if (data == null) throw Error('timeout');
        return {ok:true,status:200,json:async () => data};
    };
    return new Promise((resolve,reject) => {
        const timeout = setTimeout(() => reject(Error('timeout')), 2000);
        const finish = result => {clearTimeout(timeout); resolve(result)};
        const window = {location,KeJianBridge:{
            onResult: (_,raw) => finish(JSON.parse(raw)),
            onError: (_,error) => finish({error})
        }};
        vm.runInNewContext(script, {window, document, localStorage, fetch, setTimeout});
    });
}
const account = {retcode:'0',data:{balance:2000,stuempno:'2500000001'}};
const page = (...ids) => ({retcode:'0',list:ids.map(id=>({id,amount:-1,paytime:'20261219120000'}))});
test('ecard: normal pages, empty results, repeated pages and interrupted paging', async () => {
    for (const [pages,ids,status] of [
        [[page(1),page(2),page()],[1,2],'COMPLETE'],
        [[page()],[],'COMPLETE'], [[page(1),page(1)],[1],'PARTIAL'],
        [[null],[],'FAILED'], [[page(1),null],[1],'PARTIAL'],
        [[page(1),page(2),page(1)],[1,2],'PARTIAL']
    ]) {
        const result = await invoke(account,pages);
        for (const key of ['billsCurrent','billsPrev']) {
            assert.equal(result[key].status,status);
            assert.deepEqual(result[key].list.map(r=>r.id),ids);
        }
        assert.equal(result.sections.electricity,'FAILED');
    }
});
test('ecard: transport fallback is distinct from expired authentication',async () => {
    const offline = await invoke(null,[page(1),page()]);
    assert.equal(offline.fallbackToken,'synthetic');
    assert.equal(offline.authToken,'');
    assert.equal(offline.dom.domElecDegree,'11.2');
    const expired = await invoke({retcode:403},[page(1),page()]);
    assert.equal(expired.fallbackToken,'');
    assert.equal(expired.authToken,'');
    const denied = await invoke({retcode:401},[null]);
    assert.match(denied.error,/ECARD_AUTH_EXPIRED/);
});

