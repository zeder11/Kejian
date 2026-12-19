package com.zeder11.kejian.sit

/**
 * Read-only JavaScript bridges evaluated only on user-initiated button clicks inside
 * the authenticated SIT WebView portal. No credentials or background polling exist here.
 */
object SitJsScripts {
    internal fun withOriginCheckedMessage(
        script: String, requestId: String, marker: String = java.util.UUID.randomUUID().toString()
    ): String = """
        (function() {
            var endpoint = window.KeJianPortalSync;
            if (!endpoint) return;
            // The public cancellation marker is independent of the private request id.
            var syncMarker = '$marker';
            window.__kejianSyncMarker = syncMarker;
            function syncActive() { return window.__kejianSyncMarker === syncMarker; }
            function fetch(url, options) {
                if (!syncActive()) return Promise.reject(new Error('cancelled'));
                return window.fetch(url, options);
            }
            function send(kind, payload, isError) {
                if (!syncActive()) return;
                delete window.__kejianSyncMarker;
                endpoint.postMessage(JSON.stringify({
                    requestId: '$requestId', kind: kind, payload: payload, isError: isError
                }));
            }
            var syncReply = {
                onResult: function(kind, payload) { send(kind, payload, false); },
                onError: function(kind, payload) { send(kind, payload, true); }
            };
            ${script.replace("window.KeJianBridge", "syncReply")}
        })();
    """.trimIndent()

    internal fun cancelPendingScript(marker: String) =
        "if (window.__kejianSyncMarker === '$marker') delete window.__kejianSyncMarker;"

    // Signal only the active same-origin iframe. A failed image, fetch or previous document must not
    // turn an unrelated successful page into a network failure.
    internal fun secondClassFrameFailure(marker: String, failedUrl: String, login: Boolean): String? {
        if (!marker.matches(Regex("[a-zA-Z0-9-]+"))) return null
        val known = com.zeder11.kejian.data.SitPortalUrls
        val route = when (failedUrl) {
            known.XG_SECOND_CLASS_SUMMARY -> known.XG_SECOND_CLASS_SUMMARY
            known.XG_SECOND_CLASS_RECORDS -> known.XG_SECOND_CLASS_RECORDS
            known.XG_APPLIED_ACTIVITIES -> known.XG_APPLIED_ACTIVITIES
            else -> return null
        }
        val reason = if (login) "login" else "network"
        return """
            (function() {
                if (window.location.origin !== 'https://xg.sit.edu.cn') return;
                var frame = document.getElementById('kj-xg-$marker');
                if (frame && frame.src === '$route') frame.dataset.kjFailure = '$reason';
            })();
        """.trimIndent()
    }

    /**
     * Fetches Zhengfang timetable (`kbList` + `sjkList`) across `document` and same-origin iframes,
     * probing both current module `gnmkdm` / `N253508` and falling back to DOM `#kbgrid_table_0`.
     */
    val fetchScheduleAsync: String = """
        (function() {
            function collectDocs() {
                var docs = [document];
                try {
                    var frames = document.querySelectorAll('iframe');
                    for (var i = 0; i < frames.length; i++) {
                        try {
                            if (frames[i].contentDocument) docs.push(frames[i].contentDocument);
                        } catch (_) {}
                    }
                } catch (_) {}
                return docs;
            }
            function findField(docs, id) {
                for (var i = 0; i < docs.length; i++) {
                    var el = docs[i].getElementById(id) || docs[i].querySelector('[name="' + id + '"]');
                    if (el && el.value) return String(el.value);
                }
                return '';
            }
            function detectBaseAndGnmk(docs) {
                var urls = [window.location.href || ''];
                for (var i = 0; i < docs.length; i++) {
                    try {
                        if (docs[i].location && docs[i].location.href) urls.push(docs[i].location.href);
                    } catch (_) {}
                }
                var base = '';
                var gnmkdm = '';
                for (var u = 0; u < urls.length; u++) {
                    var href = urls[u];
                    var idx = href.indexOf('/jwglxt');
                    if (!base && idx >= 0) base = href.substring(0, idx + 7);
                    var m = href.match(/[?&]gnmkdm=([A-Za-z0-9]+)/);
                    if (!gnmkdm && m && m[1]) gnmkdm = m[1];
                }
                if (!base) base = window.location.origin + '/jwglxt';
                if (!gnmkdm) gnmkdm = 'N253508';
                return { base: base, gnmkdm: gnmkdm };
            }
            function readDomCourseField(text, fields) {
                var match = text.match(/^(课程代码|课程编号|教学班|教学班名称)\s*[:：]\s*(.*)${'$'}/);
                if (!match) return false;
                var key = match[1].indexOf('课程') === 0 ? 'kch' : 'jxbmc';
                if (!fields[key]) fields[key] = match[2].trim();
                return true;
            }
            function parseDomTimetable(docs) {
                var list = [];
                for (var d = 0; d < docs.length; d++) {
                    var doc = docs[d];
                    var cells = doc.querySelectorAll('#kbgrid_table_0 td[id*="-"], #table1 td[id*="-"]');
                    for (var i = 0; i < cells.length; i++) {
                        var td = cells[i];
                        var idParts = (td.id || '').split('-');
                        var xqj = idParts.length >= 2 ? parseInt(idParts[0], 10) : 0;
                        if (!(xqj >= 1 && xqj <= 7)) continue;
                        var blocks = td.querySelectorAll('.timetable_con');
                        for (var b = 0; b < blocks.length; b++) {
                            var blk = blocks[b];
                            var rawText = (blk.innerText || blk.textContent || '').trim();
                            if (!rawText) continue;
                            var titleEl = blk.querySelector('.title, u font, u');
                            var lines = rawText.split(/\r?\n/).map(function(s){ return s.trim(); }).filter(Boolean);
                            var kcmc = titleEl ? (titleEl.innerText || titleEl.textContent || '').trim() : (lines[0] || '');
                            kcmc = kcmc.replace(/[★☆◆▲●■]+/g, '').trim();
                            var jcMatch = rawText.match(/\(?\s*(\d+(?:-\d+)?)\s*节\s*\)?/);
                            var jcs = jcMatch ? jcMatch[1] : (idParts[1] || '');
                            var zcdMatch = rawText.match(/([0-9,\-、~～至]+周(?:\s*[\(（]?[单双全]周?[\)）]?)*)/);
                            var zcd = zcdMatch ? zcdMatch[1].replace(/\s+/g, '') : '';
                            var cdmc = '';
                            var xm = '';
                            var fields = { kch: '', jxbmc: '' };
                            for (var l = 0; l < lines.length; l++) {
                                var line = lines[l];
                                if (readDomCourseField(line, fields)) continue;
                                if (!cdmc && (/地点|校区|楼|教|室|场|中心/.test(line) && !/周/.test(line))) {
                                    cdmc = line.replace(/^上课地点[:：]?\s*/, '');
                                }
                                if (/教师[:：]/.test(line)) {
                                    xm = line.replace(/^.*教师[:：]\s*/, '');
                                }
                            }
                            if (kcmc && jcs && zcd) {
                                list.push({
                                    kcmc: kcmc, xqj: String(xqj), jcs: jcs, zcd: zcd, cdmc: cdmc, xm: xm,
                                    kch: fields.kch, jxbmc: fields.jxbmc
                                });
                            }
                        }
                    }
                    if (list.length > 0) break;
                }
                return list;
            }
            function parseDomSjk(docs) {
                var list = [];
                for (var d = 0; d < docs.length; d++) {
                    var doc = docs[d];
                    var rows = doc.querySelectorAll('#table2 tbody tr, #kblist_table tbody tr, #xsyxxkb tbody tr, #qt_table tbody tr');
                    for (var i = 0; i < rows.length; i++) {
                        var tds = rows[i].querySelectorAll('td');
                        if (!tds || tds.length === 0) continue;
                        var table = rows[i].closest('table');
                        var headers = table ? table.querySelectorAll('thead tr:last-child th, thead tr:last-child td') : [];
                        var texts = [];
                        var fields = { kch: '', jxbmc: '' };
                        for (var c = 0; c < tds.length; c++) {
                            var t = (tds[c].innerText || tds[c].textContent || '').trim();
                            if (!t || readDomCourseField(t, fields)) continue;
                            if (headers.length === tds.length) {
                                var label = (headers[c].innerText || headers[c].textContent || '').trim();
                                if (readDomCourseField(label + '：' + t, fields)) continue;
                            }
                            texts.push(t);
                        }
                        if (texts.length === 0) continue;
                        var joined = texts.join(' ');
                        if (/^(课程|名称|实践|序号)/.test(texts[0])) continue;
                        var weekM = joined.match(/([0-9,\-、~～至]+周(?:\s*[\(（]?[单双全]周?[\)）]?)*)/);
                        var weeks = weekM ? weekM[1].replace(/\s+/g, '') : '';
                        if (texts[0] && (weeks || /尔雅|超星|智慧树|慕课|线上|网络|通识/.test(joined))) {
                            list.push({
                                kcmc: texts[0], jsxm: texts[1] || '', qsjsz: weeks, xkbz: joined,
                                kch: fields.kch, jxbmc: fields.jxbmc
                            });
                        }
                    }
                }
                return list;
            }

            function hasJwxtAuthDeniedDom() {
                try {
                    var text = ((document.body && (document.body.innerText || document.body.textContent)) || '').trim();
                    return text.length > 0 && text.length <= 1200 && /无访问权限|没有访问权限|无权访问|登录超时|会话已过期/.test(text);
                } catch (_) {
                    return false;
                }
            }
            function isJwxtAuthDenied(res) {
                if (!res) return false;
                if (res.httpStatus === 401 || res.httpStatus === 403) return true;
                if (/login_slogin|authserver\.sit\.edu\.cn/i.test(res.url || '')) return true;
                var t = (res.text || '').trim();
                return t.charAt(0) !== '{' && /无访问权限|没有访问权限|无权访问|登录超时|会话已过期|login_slogin/i.test(t);
            }

            try {
                var docs = collectDocs();
                var meta = detectBaseAndGnmk(docs);
                var xnm = findField(docs, 'xnm');
                var xqm = findField(docs, 'xqm');
                if (!xnm || !xqm) {
                    var now = new Date();
                    var m = now.getMonth() + 1;
                    var y = now.getFullYear();
                    if (!xnm) xnm = String(m >= 8 ? y : y - 1);
                    if (!xqm) xqm = (m >= 8 || m === 1) ? '3' : '12';
                }
                var domList = parseDomTimetable(docs);
                var domSjkList = parseDomSjk(docs);
                if (domList.length === 0 && domSjkList.length === 0 && hasJwxtAuthDeniedDom()) {
                    window.KeJianBridge.onError('schedule', 'JWXT_AUTH_EXPIRED:正方教务无访问权限或登录已失效');
                    return;
                }

                function postKb(extraBody) {
                    var body = 'xnm=' + encodeURIComponent(xnm) + '&xqm=' + encodeURIComponent(xqm) + extraBody;
                    return fetch(meta.base + '/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=' + meta.gnmkdm, {
                        method: 'POST',
                        credentials: 'include',
                        redirect: 'manual',
                        headers: { 'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8' },
                        body: body
                    }).then(function(r) {
                        if (r.type === 'opaqueredirect') return { authRedirect: true };
                        return r.text().then(function(txt) {
                            return { httpStatus: r.status, ok: r.ok, url: r.url || '', text: txt };
                        });
                    });
                }

                postKb('&kzlx=ck').then(function(res1) {
                    if (res1.authRedirect) {
                        window.KeJianBridge.onError('schedule', 'JWXT_AUTH_EXPIRED:正方教务登录已失效');
                        return;
                    }
                    var txt = res1.text || '';
                    var obj = null;
                    try { obj = JSON.parse(txt); } catch (_) {}
                    if (obj && Array.isArray(obj.kbList) && obj.kbList.length > 0) {
                        if (domList.length > obj.kbList.length) {
                            window.KeJianBridge.onResult('schedule', JSON.stringify({
                                kbList: domList,
                                sjkList: (Array.isArray(obj.sjkList) && obj.sjkList.length > 0) ? obj.sjkList : domSjkList
                            }));
                        } else if ((!obj.sjkList || obj.sjkList.length === 0) && domSjkList.length > 0) {
                            obj.sjkList = domSjkList;
                            window.KeJianBridge.onResult('schedule', JSON.stringify(obj));
                        } else {
                            window.KeJianBridge.onResult('schedule', txt);
                        }
                        return;
                    }
                    return postKb('').then(function(res2) {
                        if (res2.authRedirect) {
                            window.KeJianBridge.onError('schedule', 'JWXT_AUTH_EXPIRED:正方教务登录已失效');
                            return;
                        }
                        var txt2 = res2.text || '';
                        var obj2 = null;
                        try { obj2 = JSON.parse(txt2); } catch (_) {}
                        if (obj2 && Array.isArray(obj2.kbList) && obj2.kbList.length > 0) {
                            if ((!obj2.sjkList || obj2.sjkList.length === 0) && domSjkList.length > 0) {
                                obj2.sjkList = domSjkList;
                                window.KeJianBridge.onResult('schedule', JSON.stringify(obj2));
                            } else {
                                window.KeJianBridge.onResult('schedule', txt2);
                            }
                        } else if (domList.length > 0 || domSjkList.length > 0) {
                            window.KeJianBridge.onResult('schedule', JSON.stringify({ kbList: domList, sjkList: domSjkList }));
                        } else if (isJwxtAuthDenied(res2) || isJwxtAuthDenied(res1) || hasJwxtAuthDeniedDom()) {
                            window.KeJianBridge.onError('schedule', 'JWXT_AUTH_EXPIRED:正方教务无访问权限或登录已失效');
                        } else if (!res2.ok) {
                            window.KeJianBridge.onError('schedule', '课表接口返回 HTTP ' + res2.httpStatus);
                        } else if (!res1.ok && !txt2) {
                            window.KeJianBridge.onError('schedule', '课表接口返回 HTTP ' + res1.httpStatus);
                        } else {
                            var chosenKb = txt2 || txt;
                            if (chosenKb && chosenKb.trim().startsWith('{')) {
                                window.KeJianBridge.onResult('schedule', chosenKb);
                            } else {
                                window.KeJianBridge.onError('schedule', '未获取到教务课表数据');
                            }
                        }
                    });
                }).catch(function(err) {
                    if (domList.length > 0 || domSjkList.length > 0) {
                        window.KeJianBridge.onResult('schedule', JSON.stringify({ kbList: domList, sjkList: domSjkList }));
                    } else {
                        window.KeJianBridge.onError('schedule', String(err));
                    }
                });
            } catch (e) {
                window.KeJianBridge.onError('schedule', String(e));
            }
        })();
    """.trimIndent()

    private val jwxtPagedQueryHelper = """
        async function fetchPagedJwxt(url, showCount, maxPages, deadlineMs, postFn, isAuthDeniedFn) {
            function buildBody(page) {
                return 'xnm=&xqm=&queryModel.showCount=' + showCount + '&queryModel.currentPage=' + page;
            }
            function toPositiveInt(val) {
                if (val === null || val === undefined || val === '') return 0;
                var n = Number(val);
                return Number.isSafeInteger(n) && n > 0 ? n : 0;
            }
            var inconsistentTotals = false;
            function rowTotal(obj, knownRows) {
                // jqGrid can use total for pages. Never compare that alias with a known row count.
                var result = toPositiveInt(obj.totalResult);
                var count = toPositiveInt(obj.totalCount);
                var pages = toPositiveInt(obj.totalPage) || totalPage;
                if (result > 0) {
                    if (count > result && count !== pages) {
                        inconsistentTotals = true;
                        return count;
                    }
                    return result;
                }
                if (count > 0) return count;
                var fallback = toPositiveInt(obj.total);
                return knownRows > 0 || fallback === pages ? 0 : fallback;
            }
            function canonicalKey(item) {
                if (!item || typeof item !== 'object') return String(item);
                var keys = Object.keys(item).sort();
                var ordered = {};
                for (var idx = 0; idx < keys.length; idx++) {
                    ordered[keys[idx]] = item[keys[idx]];
                }
                try { return JSON.stringify(ordered); } catch (_) { return String(item); }
            }
            function postWithBudget(body, remainingMs) {
                return new Promise(function(resolve) {
                    var settled = false;
                    var timer = setTimeout(function() {
                        if (!settled) {
                            settled = true;
                            resolve({ timedOut: true });
                        }
                    }, Math.max(1000, remainingMs));
                    postFn(url, body).then(function(res) {
                        if (!settled) {
                            settled = true;
                            clearTimeout(timer);
                            resolve(res);
                        }
                    }, function(err) {
                        if (!settled) {
                            settled = true;
                            clearTimeout(timer);
                            resolve({ failed: true, error: err });
                        }
                    });
                });
            }

            var firstBudget = deadlineMs ? Math.max(2000, deadlineMs - Date.now()) : 12000;
            var firstRes = await postWithBudget(buildBody(1), firstBudget);
            if (!firstRes || firstRes.timedOut) {
                return { kind: 'timeout' };
            }
            if (firstRes.failed) {
                throw firstRes.error;
            }
            if (firstRes.authRedirect || isAuthDeniedFn(firstRes)) {
                return { kind: 'auth', res: firstRes };
            }
            if (!firstRes.ok) {
                return { kind: 'http_error', res: firstRes };
            }
            var firstText = firstRes.text || '';
            if (!firstText || firstText.trim().charAt(0) !== '{') {
                return { kind: 'not_json', res: firstRes };
            }
            var firstObj = null;
            try {
                firstObj = JSON.parse(firstText);
            } catch (_) {
                return { kind: 'ok', raw: firstText };
            }
            var listKey = firstObj && Array.isArray(firstObj.items)
                ? 'items'
                : (firstObj && Array.isArray(firstObj.data) ? 'data' : null);
            if (!listKey) {
                return { kind: 'ok', raw: firstText };
            }

            var firstList = firstObj[listKey];
            var totalPage = toPositiveInt(firstObj.totalPage);
            var totalResult = rowTotal(firstObj, 0);
            var firstPage = toPositiveInt(firstObj.currentPage);
            if (firstPage > 1) return { kind: 'wrong_page' };
            var lastCompletedPage = 1;
            var received = firstList.length;
            var allItems = firstList.slice();
            var seenKeys = new Set();
            var firstKeys = [];
            for (var fi = 0; fi < firstList.length; fi++) {
                var fk = canonicalKey(firstList[fi]);
                seenKeys.add(fk);
                firstKeys.push(fk);
            }
            var seenPageSigs = new Set();
            if (firstKeys.length > 0) {
                seenPageSigs.add(firstKeys.slice().sort().join('\n'));
            }
            var fetchedExtra = false;
            var partial = firstList.length === 0 && (totalResult > 0 || totalPage > 1);

            for (var page = lastCompletedPage + 1; page <= maxPages; page++) {
                if (firstList.length === 0) break;
                if (totalPage > 0 && page > totalPage) break;
                if (totalResult > 0 && allItems.length >= totalResult) break;
                if (totalPage <= 0 && totalResult <= 0) break;
                var remaining = deadlineMs ? (deadlineMs - Date.now()) : 12000;
                if (remaining < 600) {
                    partial = true;
                    break;
                }

                var nextRes = await postWithBudget(buildBody(page), remaining);
                if (!nextRes || nextRes.timedOut || nextRes.failed || nextRes.authRedirect || isAuthDeniedFn(nextRes) || !nextRes.ok) {
                    partial = true;
                    break;
                }
                var nextText = nextRes.text || '';
                if (!nextText || nextText.trim().charAt(0) !== '{') {
                    partial = true;
                    break;
                }
                var nextObj = null;
                try {
                    nextObj = JSON.parse(nextText);
                } catch (_) {
                    partial = true;
                    break;
                }
                var nextList = nextObj && Array.isArray(nextObj[listKey])
                    ? nextObj[listKey]
                    : (nextObj && Array.isArray(nextObj.items)
                        ? nextObj.items
                        : (nextObj && Array.isArray(nextObj.data) ? nextObj.data : null));
                if (!nextList || nextList.length === 0) {
                    partial = true;
                    break;
                }
                var returnedPage = toPositiveInt(nextObj.currentPage);
                if (returnedPage > 0 && returnedPage !== page) {
                    partial = true;
                    break;
                }

                received += nextList.length;
                var pageKeys = [];
                for (var pi = 0; pi < nextList.length; pi++) {
                    pageKeys.push(canonicalKey(nextList[pi]));
                }
                var pageSig = pageKeys.slice().sort().join('\n');
                if (seenPageSigs.has(pageSig)) {
                    partial = true;
                    break;
                }
                seenPageSigs.add(pageSig);

                var addedInPage = 0;
                var hadCrossPageDup = false;
                for (var k = 0; k < nextList.length; k++) {
                    if (seenKeys.has(pageKeys[k])) {
                        hadCrossPageDup = true;
                    } else {
                        seenKeys.add(pageKeys[k]);
                        allItems.push(nextList[k]);
                        addedInPage++;
                    }
                }
                if (addedInPage === 0) {
                    partial = true;
                    break;
                }
                if (hadCrossPageDup) {
                    partial = true;
                }
                lastCompletedPage = page;
                fetchedExtra = true;
                var nextTotalResult = rowTotal(nextObj, totalResult);
                if (nextTotalResult > 0 && totalResult > 0 && nextTotalResult !== totalResult) inconsistentTotals = true;
                if (nextTotalResult > totalResult) totalResult = nextTotalResult;
                var nextTotalPage = toPositiveInt(nextObj.totalPage);
                if (nextTotalPage > totalPage) totalPage = nextTotalPage;
            }

            if (inconsistentTotals || (totalPage > 0 && lastCompletedPage < totalPage) ||
                    (totalResult > 0 && allItems.length !== totalResult)) {
                partial = true;
            }
            if (!fetchedExtra && !partial) {
                return { kind: 'ok', raw: firstText };
            }
            var merged = Object.assign({}, firstObj, {
                kejianReceived: received,
                currentPage: lastCompletedPage
            });
            merged[listKey] = allItems;
            if (partial) {
                merged.kejianPartial = true;
            }
            if (totalResult > 0) {
                if ('totalResult' in firstObj) merged.totalResult = totalResult;
                if ('totalCount' in firstObj) merged.totalCount = totalResult;
            }
            if (totalPage > 0 && 'totalPage' in firstObj) {
                merged.totalPage = totalPage;
            }
            return { kind: 'ok', raw: JSON.stringify(merged) };
        }
    """.trimIndent().prependIndent("            ")

    val fetchExamsAsync: String = tableOrApiScript(
        kind = "exams",
        apiPath = "/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105",
        showCount = 100
    )

    val fetchGradesAsync: String = tableOrApiScript(
        kind = "grades",
        apiPath = "/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005",
        showCount = 300
    )

    /**
     * Fetches Zhengfang schedule, exams, and grades in one same-origin session on `jwxt.sit.edu.cn`.
     * Each endpoint runs with an independent timeout so a single failure never blocks the other two.
     */
    val fetchJwxtAllAsync: String = jwxtQuery(null)

    internal fun jwxtQuery(only: JwxtSection?): String {
        val onlyKey = only?.key.orEmpty()
        return """
        (function() {
            function collectDocs() {
                var docs = [document];
                try {
                    var frames = document.querySelectorAll('iframe');
                    for (var i = 0; i < frames.length; i++) {
                        try {
                            if (frames[i].contentDocument) docs.push(frames[i].contentDocument);
                        } catch (_) {}
                    }
                } catch (_) {}
                return docs;
            }
            function findField(docs, id) {
                for (var i = 0; i < docs.length; i++) {
                    var el = docs[i].getElementById(id) || docs[i].querySelector('[name="' + id + '"]');
                    if (el && el.value) return String(el.value);
                }
                return '';
            }
            function detectBaseAndGnmk(docs) {
                var urls = [window.location.href || ''];
                for (var i = 0; i < docs.length; i++) {
                    try {
                        if (docs[i].location && docs[i].location.href) urls.push(docs[i].location.href);
                    } catch (_) {}
                }
                var base = '';
                var gnmkdm = '';
                for (var u = 0; u < urls.length; u++) {
                    var href = urls[u];
                    var idx = href.indexOf('/jwglxt');
                    if (!base && idx >= 0) base = href.substring(0, idx + 7);
                    var m = href.match(/[?&]gnmkdm=([A-Za-z0-9]+)/);
                    if (!gnmkdm && m && m[1]) gnmkdm = m[1];
                }
                if (!base) base = window.location.origin + '/jwglxt';
                if (!gnmkdm) gnmkdm = 'N253508';
                return { base: base, gnmkdm: gnmkdm };
            }
            function withTimeout(promise, ms, label) {
                return new Promise(function(resolve) {
                    var settled = false;
                    var timer = setTimeout(function() {
                        if (!settled) {
                            settled = true;
                            resolve({ ok: false, error: label + '加载超时' });
                        }
                    }, ms);
                    promise.then(function(val) {
                        if (!settled) {
                            settled = true;
                            clearTimeout(timer);
                            resolve(val);
                        }
                    }, function(err) {
                        if (!settled) {
                            settled = true;
                            clearTimeout(timer);
                            resolve({ ok: false, error: String(err) });
                        }
                    });
                });
            }
            function isJwxtAuthDenied(res) {
                if (!res) return false;
                if (res.httpStatus === 401 || res.httpStatus === 403) return true;
                if (/login_slogin|authserver\.sit\.edu\.cn/i.test(res.url || '')) return true;
                var t = (res.text || '').trim();
                return t.charAt(0) !== '{' && /无访问权限|没有访问权限|无权访问|登录超时|会话已过期|login_slogin/i.test(t);
            }
            function postForm(url, body) {
                return fetch(url, {
                    method: 'POST',
                    credentials: 'include',
                    redirect: 'manual',
                    headers: { 'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8' },
                    body: body
                }).then(function(r) {
                    if (r.type === 'opaqueredirect') return { authRedirect: true };
                    return r.text().then(function(txt) {
                        return { httpStatus: r.status, ok: r.ok, url: r.url || '', text: txt };
                    });
                });
            }
$jwxtPagedQueryHelper

            try {
                var docs = collectDocs();
                var meta = detectBaseAndGnmk(docs);
                var xnm = findField(docs, 'xnm');
                var xqm = findField(docs, 'xqm');
                if (!xnm || !xqm) {
                    var now = new Date();
                    var m = now.getMonth() + 1;
                    var y = now.getFullYear();
                    if (!xnm) xnm = String(m >= 8 ? y : y - 1);
                    if (!xqm) xqm = (m >= 8 || m === 1) ? '3' : '12';
                }

                var only = '$onlyKey';
                var scheduleTask = only && only !== 'schedule' ? undefined : withTimeout((function() {
                    var kbUrl = meta.base + '/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=' + meta.gnmkdm;
                    var baseBody = 'xnm=' + encodeURIComponent(xnm) + '&xqm=' + encodeURIComponent(xqm);
                    return postForm(kbUrl, baseBody + '&kzlx=ck').then(function(res) {
                        if (res.authRedirect || isJwxtAuthDenied(res)) {
                            return { ok: false, error: 'JWXT_AUTH_EXPIRED:正方教务无访问权限或登录已失效' };
                        }
                        if (!res.ok) return { ok: false, error: '课表接口返回 HTTP ' + res.httpStatus };
                        try {
                            var obj = JSON.parse(res.text);
                            if (obj && Array.isArray(obj.kbList) && obj.kbList.length > 0) {
                                return { ok: true, raw: res.text };
                            }
                        } catch (_) {}
                        return postForm(kbUrl, baseBody).then(function(res2) {
                            if (res2.authRedirect || isJwxtAuthDenied(res2)) {
                                return { ok: false, error: 'JWXT_AUTH_EXPIRED:正方教务无访问权限或登录已失效' };
                            }
                            if (!res2.ok) return { ok: false, error: '课表接口返回 HTTP ' + res2.httpStatus };
                            var chosen = res2.text || res.text;
                            if (chosen && chosen.trim().startsWith('{')) {
                                return { ok: true, raw: chosen };
                            }
                            return { ok: false, error: '未获取到课表数据' };
                        });
                    });
                })(), 12000, '课表');

                var examsTask = only && only !== 'exams' ? undefined : withTimeout(
                    fetchPagedJwxt(
                        meta.base + '/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105',
                        100,
                        10,
                        Date.now() + 14000,
                        postForm,
                        isJwxtAuthDenied
                    ).then(function(outcome) {
                        if (outcome.kind === 'timeout') {
                            return { ok: false, error: '考试加载超时' };
                        }
                        if (outcome.kind === 'wrong_page') {
                            return { ok: false, error: '考试首页页码不符，未写入，请重试' };
                        }
                        if (outcome.kind === 'auth') {
                            return { ok: false, error: 'JWXT_AUTH_EXPIRED:正方教务无访问权限或登录已失效' };
                        }
                        if (outcome.kind === 'http_error') {
                            return { ok: false, error: '考试接口返回 HTTP ' + outcome.res.httpStatus };
                        }
                        if (outcome.kind === 'ok') return { ok: true, raw: outcome.raw };
                        return { ok: false, error: '未获取到考试数据' };
                    }),
                    18000,
                    '考试'
                );

                var gradesTask = only && only !== 'grades' ? undefined : withTimeout(
                    fetchPagedJwxt(
                        meta.base + '/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005',
                        300,
                        10,
                        Date.now() + 14000,
                        postForm,
                        isJwxtAuthDenied
                    ).then(function(outcome) {
                        if (outcome.kind === 'timeout') {
                            return { ok: false, error: '成绩加载超时' };
                        }
                        if (outcome.kind === 'wrong_page') {
                            return { ok: false, error: '成绩首页页码不符，未写入，请重试' };
                        }
                        if (outcome.kind === 'auth') {
                            return { ok: false, error: 'JWXT_AUTH_EXPIRED:正方教务无访问权限或登录已失效' };
                        }
                        if (outcome.kind === 'http_error') {
                            return { ok: false, error: '成绩接口返回 HTTP ' + outcome.res.httpStatus };
                        }
                        if (outcome.kind === 'ok') return { ok: true, raw: outcome.raw };
                        return { ok: false, error: '未获取到成绩数据' };
                    }),
                    18000,
                    '成绩'
                );

                Promise.all([scheduleTask, examsTask, gradesTask]).then(function(results) {
                    window.KeJianBridge.onResult('jwxt_all', JSON.stringify({
                        queriedXnm: xnm,
                        queriedXqm: xqm,
                        schedule: results[0],
                        exams: results[1],
                        grades: results[2]
                    }));
                }).catch(function(err) {
                    window.KeJianBridge.onError('jwxt_all', '一键同步教务失败：' + String(err));
                });
            } catch (e) {
                window.KeJianBridge.onError('jwxt_all', '一键同步教务失败：' + String(e));
            }
        })();
    """.trimIndent()
    }

    private fun tableOrApiScript(kind: String, apiPath: String, showCount: Int): String = """
        (function() {
            function collectDocs() {
                var docs = [document];
                try {
                    var frames = document.querySelectorAll('iframe');
                    for (var i = 0; i < frames.length; i++) {
                        try {
                            if (frames[i].contentDocument) docs.push(frames[i].contentDocument);
                        } catch (_) {}
                    }
                } catch (_) {}
                return docs;
            }
            function readDomGrid() {
                var docs = collectDocs();
                for (var d = 0; d < docs.length; d++) {
                    var doc = docs[d];
                    var table = doc.getElementById('tabGrid') || doc.querySelector('table.ui-jqgrid-btable');
                    if (!table) continue;
                    var wrapper = table.closest('.ui-jqgrid-view') || doc;
                    var ths = wrapper.querySelectorAll('.ui-jqgrid-htable th, thead th');
                    var headers = [];
                    for (var i = 0; i < ths.length; i++) {
                        headers.push((ths[i].innerText || ths[i].textContent || '').trim());
                    }
                    var headerJoined = headers.join('|');
                    var headerMatchesKind = '$kind' === 'exams'
                        ? (headerJoined.indexOf('考试时间') >= 0 || headerJoined.indexOf('考试地点') >= 0)
                        : ('$kind' === 'grades'
                            ? (headerJoined.indexOf('成绩') >= 0 && (headerJoined.indexOf('学分') >= 0 || headerJoined.indexOf('课程名称') >= 0 || headerJoined.indexOf('绩点') >= 0))
                            : true);
                    if (!headerMatchesKind) continue;
                    var rows = table.querySelectorAll('tbody tr.jqgrow, tbody tr');
                    var items = [];
                    for (var r = 0; r < rows.length; r++) {
                        var tds = rows[r].querySelectorAll('td');
                        if (!tds || tds.length === 0) continue;
                        var obj = {};
                        var nonEmpty = false;
                        for (var c = 0; c < tds.length; c++) {
                            var key = headers[c] || ('col' + c);
                            var val = (tds[c].innerText || tds[c].textContent || '').trim();
                            if (val) nonEmpty = true;
                            if (key) obj[key] = val;
                        }
                        if (nonEmpty) items.push(obj);
                    }
                    if (items.length > 0) return JSON.stringify({ items: items, kejianPartial: true, kejianDom: true });
                }
                return null;
            }
            function hasJwxtAuthDeniedDom() {
                try {
                    var text = ((document.body && (document.body.innerText || document.body.textContent)) || '').trim();
                    return text.length > 0 && text.length <= 1200 && /无访问权限|没有访问权限|无权访问|登录超时|会话已过期/.test(text);
                } catch (_) {
                    return false;
                }
            }
            function isJwxtAuthDenied(res) {
                if (!res) return false;
                if (res.httpStatus === 401 || res.httpStatus === 403) return true;
                if (/login_slogin|authserver\.sit\.edu\.cn/i.test(res.url || '')) return true;
                var t = (res.text || '').trim();
                return t.charAt(0) !== '{' && /无访问权限|没有访问权限|无权访问|登录超时|会话已过期|login_slogin/i.test(t);
            }
            function postForm(url, body) {
                return fetch(url, {
                    method: 'POST',
                    credentials: 'include',
                    redirect: 'manual',
                    headers: { 'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8' },
                    body: body
                }).then(function(r) {
                    if (r.type === 'opaqueredirect') return { authRedirect: true };
                    return r.text().then(function(txt) {
                        return { httpStatus: r.status, ok: r.ok, url: r.url || '', text: txt };
                    });
                });
            }
$jwxtPagedQueryHelper
            try {
                var domImmediate = readDomGrid();
                if (!domImmediate && hasJwxtAuthDeniedDom()) {
                    window.KeJianBridge.onError('$kind', 'JWXT_AUTH_EXPIRED:正方教务无访问权限或登录已失效');
                    return;
                }
                var href = window.location.href || '';
                var idx = href.indexOf('/jwglxt');
                var base = idx >= 0 ? href.substring(0, idx + 7) : (window.location.origin + '/jwglxt');
                fetchPagedJwxt(
                    base + '$apiPath',
                    $showCount,
                    10,
                    Date.now() + 18000,
                    postForm,
                    isJwxtAuthDenied
                ).then(function(outcome) {
                    var res = outcome.res || {};
                    if (outcome.kind === 'wrong_page') {
                        window.KeJianBridge.onError('$kind', '首页页码不符，未写入，请重试');
                        return;
                    }
                    if (outcome.kind === 'timeout') {
                        window.KeJianBridge.onError('$kind', '正方教务加载超时，请确认校园网或 EasyConnect 后重试');
                        return;
                    }
                    if (outcome.kind === 'auth') {
                        if (res.authRedirect) {
                            window.KeJianBridge.onError('$kind', 'JWXT_AUTH_EXPIRED:正方教务登录已失效');
                        } else if (res.httpStatus === 401 || res.httpStatus === 403) {
                            window.KeJianBridge.onError('$kind', 'JWXT_AUTH_EXPIRED:正方教务接口返回 HTTP ' + res.httpStatus);
                        } else {
                            window.KeJianBridge.onError('$kind', 'JWXT_AUTH_EXPIRED:正方教务无访问权限或登录已失效');
                        }
                        return;
                    }
                    if (outcome.kind === 'http_error') {
                        var domErrFallback = readDomGrid();
                        if (domErrFallback) window.KeJianBridge.onResult('$kind', domErrFallback);
                        else window.KeJianBridge.onError('$kind', '接口返回 HTTP ' + res.httpStatus);
                        return;
                    }
                    if (outcome.kind === 'ok') {
                        var txt = outcome.raw || '';
                        if (txt && txt.trim().startsWith('{')) {
                            window.KeJianBridge.onResult('$kind', txt);
                            return;
                        }
                    }
                    var dom = readDomGrid();
                    if (dom) {
                        window.KeJianBridge.onResult('$kind', dom);
                    } else if (hasJwxtAuthDeniedDom() || isJwxtAuthDenied(res)) {
                        window.KeJianBridge.onError('$kind', 'JWXT_AUTH_EXPIRED:正方教务无访问权限或登录已失效');
                    } else {
                        window.KeJianBridge.onError('$kind', '请先进入教务系统对应查询页面后再点同步');
                    }
                }).catch(function(err) {
                    var dom = readDomGrid();
                    if (dom) window.KeJianBridge.onResult('$kind', dom);
                    else window.KeJianBridge.onError('$kind', String(err));
                });
            } catch (e) {
                var dom = readDomGrid();
                if (dom) window.KeJianBridge.onResult('$kind', dom);
                else window.KeJianBridge.onError('$kind', String(e));
            }
        })();
    """.trimIndent()

    /**
     * Fetches SIT eCard account balance and recent bills directly from `ecard.sit.edu.cn/openservice`
     * using the logged-in `accessToken` cookie, with DOM scraping fallback.
     */
    fun fetchEcardDataAsync(silent: Boolean = false): String {
        val bridgeKind = if (silent) "ecard_auto" else "ecard"
        return """
        (function() {
            if (window.location.origin !== 'https://ecard.sit.edu.cn') {
                window.KeJianBridge.onError('$bridgeKind', '请先切换到「电子校园卡」并完成登录后再同步');
                return;
            }
            function readCookie(name) {
                var parts = (document.cookie || '').split(';');
                for (var i = 0; i < parts.length; i++) {
                    var item = parts[i].trim();
                    if (item.indexOf(name + '=') === 0) {
                        return decodeURIComponent(item.substring(name.length + 1));
                    }
                }
                return '';
            }
            function unwrapUniVal(raw) {
                if (!raw) return null;
                if (typeof raw === 'string' && (raw.charAt(0) === '{' || raw.charAt(0) === '[')) {
                    try {
                        var parsed = JSON.parse(raw);
                        if (parsed && typeof parsed === 'object' && ('data' in parsed) && ('type' in parsed)) {
                            return parsed.data;
                        }
                        return parsed;
                    } catch (_) {}
                }
                return raw;
            }
            function readToken() {
                var t = readCookie('accessToken');
                if (t) return t;
                try {
                    var keys = ['accessToken', 'token', 'sw-Authorization'];
                    for (var i = 0; i < keys.length; i++) {
                        var v = unwrapUniVal(localStorage.getItem(keys[i]));
                        if (v) return String(v);
                    }
                } catch (_) {}
                return '';
            }
            function readBoundRoom() {
                try {
                    var b = unwrapUniVal(localStorage.getItem('isBindEleroom'));
                    var roomName = unwrapUniVal(localStorage.getItem('roomName'));
                    if (b && typeof b === 'object' && b.elcsysid) {
                        return { params: b, roomName: roomName ? String(roomName) : '' };
                    }
                } catch (_) {}
                return null;
            }
            function scrapeDom() {
                var balText = '';
                var balEl = document.querySelector('.balance-item-num-num, .balance-item-num');
                if (balEl) {
                    var cand = (balEl.innerText || balEl.textContent || '').trim();
                    if (/\d/.test(cand)) balText = cand;
                }
                if (!balText) {
                    var all = document.querySelectorAll('uni-text, span, div, p');
                    for (var i = 0; i < all.length; i++) {
                        var el = all[i];
                        if (el.children && el.children.length > 0) continue;
                        var txt = (el.innerText || el.textContent || '').trim();
                        if (/^[¥￥]\s*-?\d+(?:\.\d{1,2})?${'$'}/.test(txt)) {
                            balText = txt;
                            break;
                        }
                    }
                }
                var items = [];
                var rows = document.querySelectorAll('.bills-scroll-item');
                for (var j = 0; j < rows.length; j++) {
                    var rtxt = (rows[j].innerText || rows[j].textContent || '').trim();
                    if (rtxt) items.push(rtxt);
                }
                var domRoomName = '';
                var domElecDegree = '';
                if ((window.location.href || '').indexOf('elec') >= 0) {
                    var inputs = document.querySelectorAll('input');
                    var formTexts = document.querySelectorAll('.u-form-item__body__right');
                    var vals = [];
                    for (var k = 0; k < inputs.length; k++) {
                        if (inputs[k].readOnly && inputs[k].value && inputs[k].value !== '-') {
                            vals.push(inputs[k].value.trim());
                        }
                    }
                    if (vals.length >= 2) {
                        domRoomName = vals[0];
                        domElecDegree = vals[1];
                    } else if (formTexts.length >= 2) {
                        domRoomName = (formTexts[0].innerText || '').trim();
                        domElecDegree = (formTexts[1].innerText || '').trim();
                    }
                }
                return {
                    domBalanceText: balText,
                    domBillTexts: items,
                    domRoomName: domRoomName,
                    domElecDegree: domElecDegree
                };
            }
            function ymRange(dateObj) {
                var y = dateObj.getFullYear();
                var m = dateObj.getMonth() + 1;
                var mm = m < 10 ? ('0' + m) : String(m);
                var lastDay = new Date(y, m, 0).getDate();
                var dd = lastDay < 10 ? ('0' + lastDay) : String(lastDay);
                return { start: String(y) + mm + '01', end: String(y) + mm + dd };
            }
            function hasAuthDeniedDom() {
                var txt = (document.body && (document.body.innerText || document.body.textContent)) || '';
                return /无访问权限|没有访问权限|暂无访问权限|请先登录|登录已过期|登录过期|会话已过期|未授权/.test(txt);
            }
            function isAuthFailureJson(obj) {
                if (!obj || typeof obj !== 'object') return false;
                var code = obj.retcode != null ? String(obj.retcode) : (obj.code != null ? String(obj.code) : '');
                var msg = String(obj.retmsg || obj.message || obj.msg || obj.errmsg || '');
                if (code === '401' || code === '403') return true;
                return /无访问权限|没有访问权限|暂无访问权限|未登录|登录已过期|登录过期|会话过期|未授权|token.*失效|token.*过期/i.test(msg);
            }
            function runWithToken(rawToken, dom, bound) {
                if (!rawToken) {
                    if (hasAuthDeniedDom()) {
                        window.KeJianBridge.onError('$bridgeKind', 'ECARD_AUTH_EXPIRED:电子校园卡提示无访问权限，请从融合门户点击「业务系统 → 校园卡业务」进入');
                        return;
                    }
                    if (dom.domBalanceText || dom.domElecDegree) {
                        window.KeJianBridge.onResult('$bridgeKind', JSON.stringify({ account: null, billsCurrent: null, billsPrev: null, elecRoom: null, boundRoomName: bound ? bound.roomName : '', boundRoomParams: (bound && bound.params) ? bound.params : null, authToken: '', dom: dom }));
                    } else {
                        window.KeJianBridge.onError('$bridgeKind', 'ECARD_AUTH_EXPIRED:尚未检测到电子校园卡登录凭证，请从融合门户点击「业务系统 → 校园卡业务」进入');
                    }
                    return;
                }
                var authHeader = rawToken.indexOf('Bearer ') === 0 ? rawToken : ('Bearer ' + rawToken);
                var base = window.location.origin + '/openservice';
                var headers = { 'sw-Authorization': authHeader, 'content-type': 'application/json' };
                var now = new Date();
                var prev = new Date(now.getFullYear(), now.getMonth() - 1, 1);
                var curRange = ymRange(now);
                var prevRange = ymRange(prev);
                var authExpiredCount = 0;
                var okCount = 0;
                function postJson(path, body) {
                    return fetch(base + path, {
                        method: 'POST',
                        credentials: 'include',
                        redirect: 'error',
                        headers: headers,
                        body: JSON.stringify(body || {})
                    }).then(function(r) {
                        if (r.status === 401 || r.status === 403) {
                            authExpiredCount++;
                            throw new Error('AUTH_EXPIRED');
                        }
                        if (!r.ok) throw new Error('HTTP ' + r.status);
                        return r.json().then(function(data) {
                            if (isAuthFailureJson(data)) {
                                authExpiredCount++;
                                throw new Error('AUTH_EXPIRED');
                            }
                            okCount++;
                            return data;
                        });
                    });
                }
                function fetchBills(range) {
                    var rows = [];
                    var seen = new Set();
                    function incomplete() {
                        return { list: rows, status: rows.length ? 'PARTIAL' : 'FAILED' };
                    }
                    function fetchPage(page) {
                        if (page > 12) return Promise.resolve(incomplete());
                        return postJson('/miniprogram/getbilldata', {
                            pageno: page, pagesize: 50, startdate: range.start, enddate: range.end
                        }).then(function(result) {
                            if (!result || (result.retcode != null && String(result.retcode) !== '0')) return incomplete();
                            var data = result.data;
                            var inner = data && data.data;
                            var pageRows = (inner && inner.list) || (data && data.list) || result.list;
                            if (!Array.isArray(pageRows)) return incomplete();
                            if (!pageRows.length) return { list: rows, status: 'COMPLETE' };
                            var signature = JSON.stringify(pageRows);
                            if (seen.has(signature)) return incomplete();
                            seen.add(signature);
                            rows = rows.concat(pageRows);
                            return fetchPage(page + 1);
                        }, incomplete);
                    }
                    return fetchPage(1);
                }
                Promise.all([
                    postJson('/miniprogram/accountinfo', {}).catch(function() { return null; }),
                    fetchBills(curRange),
                    fetchBills(prevRange),
                    (bound && bound.params) ? postJson('/miniprogram/queryroominfo', bound.params).catch(function() { return null; }) : Promise.resolve(null)
                ]).then(function(res) {
                    var hasAnyBills = (res[1] && res[1].list && res[1].list.length > 0) || (res[2] && res[2].list && res[2].list.length > 0);
                    var hasAccountOk = !!(res[0] && (res[0].retcode == null || String(res[0].retcode) === '0'));
                    if ((authExpiredCount > 0 || hasAuthDeniedDom()) && !hasAccountOk && !hasAnyBills && !res[3]) {
                        window.KeJianBridge.onError('$bridgeKind', 'ECARD_AUTH_EXPIRED:电子校园卡无访问权限或登录已过期，请从融合门户点击「业务系统 → 校园卡业务」进入');
                        return;
                    }
                    window.KeJianBridge.onResult('$bridgeKind', JSON.stringify({
                        account: res[0],
                        billsCurrent: res[1],
                        billsPrev: res[2],
                        elecRoom: res[3],
                        boundRoomName: bound ? bound.roomName : '',
                        boundRoomParams: (bound && bound.params) ? bound.params : null,
                        authToken: hasAccountOk ? rawToken : '',
                        // A transport failure can only reuse the exact local session, never establish one.
                        fallbackToken: !res[0] && authExpiredCount === 0 && !hasAuthDeniedDom() ? rawToken : '',
                        sections: {
                            currentBills: res[1].status,
                            previousBills: res[2].status,
                            electricity: (bound && bound.params) ? (res[3] ? 'COMPLETE' : 'FAILED') : 'SKIPPED'
                        },
                        dom: dom
                    }));
                }).catch(function(err) {
                    if (dom.domBalanceText || dom.domElecDegree) {
                        window.KeJianBridge.onResult('$bridgeKind', JSON.stringify({ account: null, billsCurrent: null, billsPrev: null, elecRoom: null, boundRoomName: bound ? bound.roomName : '', boundRoomParams: (bound && bound.params) ? bound.params : null, authToken: '', fallbackToken: authExpiredCount === 0 && !hasAuthDeniedDom() ? rawToken : '', dom: dom }));
                    } else {
                        if (String(err).indexOf('AUTH_EXPIRED') >= 0) {
                            window.KeJianBridge.onError('$bridgeKind', 'ECARD_AUTH_EXPIRED:电子校园卡无访问权限或登录已过期，请从融合门户点击「业务系统 → 校园卡业务」进入');
                        } else {
                            window.KeJianBridge.onError('$bridgeKind', '同步电子校园卡失败：' + String(err));
                        }
                    }
                });
            }
            var waitCount = 0;
            function startWhenReady() {
                try {
                    var rawToken = readToken();
                    var dom = scrapeDom();
                    var bound = readBoundRoom();
                    if (!rawToken && !hasAuthDeniedDom() && !dom.domBalanceText && waitCount < 8) {
                        waitCount++;
                        setTimeout(startWhenReady, 300);
                        return;
                    }
                    runWithToken(rawToken, dom, bound);
                } catch (err) {
                    window.KeJianBridge.onError('$bridgeKind', '同步电子校园卡失败：' + String(err));
                }
            }
            startWhenReady();
        })();
    """.trimIndent()
    }

    /**
     * Overrides `window.open` on SIT portal pages (`my.sit.edu.cn` / `portal.sit.edu.cn`) and
     * accessible same-origin iframes so `_blank` / popup links navigate in the main WebView.
     */
    val patchPortalWindowOpen: String = """
        (function() {
            var origin = window.location.origin || '';
            if (origin !== 'https://my.sit.edu.cn' && origin !== 'https://portal.sit.edu.cn') return;
            function patchWindowOpen(win) {
                try {
                    if (!win || win.__kejianOpenPatched) return;
                    win.__kejianOpenPatched = true;
                    win.open = function(u) {
                        var urlStr = (u && typeof u === 'string') ? u.trim() : '';
                        if (urlStr && urlStr !== 'about:blank' && !/^javascript:/i.test(urlStr)) {
                            try {
                                (window.top || window).location.href = urlStr;
                            } catch (_) {
                                window.location.href = urlStr;
                            }
                        }
                        return window.top || win;
                    };
                } catch (_) {}
            }
            patchWindowOpen(window);
            try {
                var frames = document.querySelectorAll('iframe');
                for (var i = 0; i < frames.length; i++) {
                    try {
                        var cw = frames[i].contentWindow;
                        if (cw) patchWindowOpen(cw);
                    } catch (_) {}
                }
            } catch (_) {}
        })();
    """.trimIndent()

    /**
     * Runs on `https://my.sit.edu.cn` or `https://portal.sit.edu.cn` during guided sync to
     * navigate automatically via 「业务系统 → 目标应用」 without hitting sub-systems cold.
     */
    private fun autoNavigatePortalToTarget(targetKey: String, targetLabels: List<String>): String {
        val labelsJs = targetLabels.joinToString(", ") { "'$it'" }
        return """
        (function() {
            var origin = window.location.origin || '';
            if (origin !== 'https://my.sit.edu.cn' && origin !== 'https://portal.sit.edu.cn') return;
            try {
                if (window.__kejianPortalNavTimer) {
                    clearInterval(window.__kejianPortalNavTimer);
                    window.__kejianPortalNavTimer = null;
                }
                if (window.__kejianEcardNavTimer) {
                    clearInterval(window.__kejianEcardNavTimer);
                    window.__kejianEcardNavTimer = null;
                }
            } catch (_) {}
            function patchWindowOpen(win) {
                try {
                    if (!win || win.__kejianOpenPatched) return;
                    win.__kejianOpenPatched = true;
                    win.open = function(u) {
                        var urlStr = (u && typeof u === 'string') ? u.trim() : '';
                        if (urlStr && urlStr !== 'about:blank' && !/^javascript:/i.test(urlStr)) {
                            try {
                                (window.top || window).location.href = urlStr;
                            } catch (_) {
                                window.location.href = urlStr;
                            }
                        }
                        return window.top || win;
                    };
                } catch (_) {}
            }
            patchWindowOpen(window);
            function getAllDocs() {
                var docs = [document];
                try {
                    var frames = document.querySelectorAll('iframe');
                    for (var i = 0; i < frames.length; i++) {
                        try {
                            var cw = frames[i].contentWindow;
                            var cd = frames[i].contentDocument || (cw && cw.document);
                            if (cw) patchWindowOpen(cw);
                            if (cd) docs.push(cd);
                        } catch (_) {}
                    }
                } catch (_) {}
                return docs;
            }
            function labelOf(el) {
                if (!el) return '';
                var txt = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
                if (txt) return txt;
                if (el.getAttribute) {
                    return (el.getAttribute('alt') || el.getAttribute('title') || '').trim();
                }
                return '';
            }
            function isVisible(el) {
                return !!(el && (el.offsetWidth > 0 || el.offsetHeight > 0 || (el.getClientRects && el.getClientRects().length > 0)));
            }
            function toClickableTarget(el) {
                var cur = el;
                for (var depth = 0; depth < 5 && cur; depth++) {
                    var tag = (cur.tagName || '').toUpperCase();
                    var role = cur.getAttribute ? cur.getAttribute('role') : '';
                    var cls = (typeof cur.className === 'string' ? cur.className : '').toLowerCase();
                    if (tag === 'A' || tag === 'BUTTON' || role === 'button' || role === 'menuitem' || role === 'tab' ||
                        cls.indexOf('card') >= 0 || cls.indexOf('item') >= 0 || cls.indexOf('menu') >= 0 || cls.indexOf('app') >= 0) {
                        return cur;
                    }
                    cur = cur.parentElement;
                }
                return el;
            }
            function findBestClickable(docs, exactLabels) {
                var best = null;
                var bestLen = 999999;
                for (var d = 0; d < docs.length; d++) {
                    var doc = docs[d];
                    var nodes = doc.querySelectorAll('a, button, li, div, span, p, img[alt]');
                    for (var i = 0; i < nodes.length; i++) {
                        var node = nodes[i];
                        if (!isVisible(node)) continue;
                        var label = labelOf(node);
                        if (!label || label.length > 32) continue;
                        var exactIdx = exactLabels.indexOf(label);
                        if (exactIdx >= 0) {
                            var childCount = node.children ? node.children.length : 0;
                            var score = exactIdx * 1000 + childCount * 100 + label.length;
                            if (score < bestLen) {
                                bestLen = score;
                                best = toClickableTarget(node);
                            }
                        } else {
                            var stripped = label.replace(/[\(（][^\)）]{1,8}[\)）]${'$'}/, '').trim();
                            var normIdx = (stripped && stripped !== label) ? exactLabels.indexOf(stripped) : -1;
                            if (normIdx >= 0) {
                                var childCount2 = node.children ? node.children.length : 0;
                                var score2 = 50000 + normIdx * 1000 + childCount2 * 100 + label.length;
                                if (score2 < bestLen) {
                                    bestLen = score2;
                                    best = toClickableTarget(node);
                                }
                            }
                        }
                    }
                }
                return best;
            }
            function triggerClick(el) {
                if (!el) return;
                try {
                    var anchor = (el.tagName && el.tagName.toUpperCase() === 'A') ? el : (el.closest ? el.closest('a[href]') : null);
                    var href = anchor ? (anchor.getAttribute('href') || '') : '';
                    var hadBlank = anchor && anchor.getAttribute('target') === '_blank';
                    if (anchor && /^https?:\/\//i.test(href)) {
                        if (hadBlank) {
                            anchor.setAttribute('target', '_top');
                        } else {
                            anchor.removeAttribute('target');
                        }
                    }
                    el.click();
                } catch (_) {}
            }
            var targetLabels = [$labelsJs];
            var tries = 0;
            function step() {
                tries++;
                var docs = getAllDocs();
                var targetBtn = findBestClickable(docs, targetLabels);
                if (targetBtn) {
                    var lastClickAt = window.__kejianLastPortalClickAt_$targetKey || 0;
                    var clickCount = window.__kejianPortalTargetClicks_$targetKey || 0;
                    if (lastClickAt && Date.now() - lastClickAt < 2500) {
                        return clickCount >= 2 || tries >= 14;
                    }
                    if (clickCount >= 2) {
                        return true;
                    }
                    window.__kejianLastPortalClickAt_$targetKey = Date.now();
                    window.__kejianPortalTargetClicks_$targetKey = clickCount + 1;
                    triggerClick(targetBtn);
                    return (clickCount + 1) >= 2 || tries >= 14;
                }
                var bizClicks = window.__kejianBizClickCount || 0;
                var lastBizAt = window.__kejianLastBizClickAt || 0;
                if (bizClicks < 2 && (!lastBizAt || Date.now() - lastBizAt >= 2000)) {
                    var bizBtn = findBestClickable(docs, ['业务系统']);
                    if (bizBtn) {
                        window.__kejianLastBizClickAt = Date.now();
                        window.__kejianBizClickCount = bizClicks + 1;
                        triggerClick(bizBtn);
                    }
                }
                return tries >= 14;
            }
            if (!step()) {
                window.__kejianPortalNavTimer = setInterval(function() {
                    if (step() && window.__kejianPortalNavTimer) {
                        clearInterval(window.__kejianPortalNavTimer);
                        window.__kejianPortalNavTimer = null;
                    }
                }, 400);
            }
        })();
    """.trimIndent()
    }

    val autoNavigatePortalToEcard: String = autoNavigatePortalToTarget(
        targetKey = "ecard",
        targetLabels = listOf("校园卡业务", "电子校园卡", "校园卡")
    )

    val autoNavigatePortalToJwxt: String = autoNavigatePortalToTarget(
        targetKey = "jwxt",
        targetLabels = listOf("教务系统", "正方教务", "本科教务", "本科生教务", "教务管理系统", "教务管理")
    )

    private val secondClassStudentIdExtractor = """
        function extractStudentId(lines) {
            var cleaned = [];
            for (var c = 0; c < lines.length; c++) {
                var text = String(lines[c] || '').replace(/[\u200B-\u200D\uFEFF]/g, '').trim();
                if (text) cleaned.push(text);
            }
            var idOnly = /^[（(]?(\d{8,12})[）)]?${'$'}/;
            for (var i = 0; i < cleaned.length; i++) {
                var line = cleaned[i];
                var labeled = line.match(/(?:^|[\s，,;；|])学号\s*[:：]?\s*(\d{8,12})(?!\d)/);
                if (labeled) return labeled[1];
                if (/^学号\s*[:：]?${'$'}/.test(line)) {
                    var next = (cleaned[i + 1] || '').match(idOnly);
                    if (next) return next[1];
                }
            }

            var controls = ['全选', '导出', '重置条件', '第二课堂学分情况', '班级', '年级', '学院', '专业', '活动编号', '项目编号', '记录编号', '编号', '创建时间', '活动名称', '项目名称', '主办方', '活动时间', '活动地点', '审核状态', '联系电话', '手机号', '电话', '群号', 'QQ群', 'QQ'];
            var forbiddenPrefix = /班级|年级|学院|专业|编号|创建时间|活动|项目|主办方|审核|群号|电话|手机|qq|微信/i;
            function isValidProfilePrefix(label) {
                var compact = String(label || '').replace(/\s+/g, '');
                if (compact.length < 2) return false;
                if (controls.indexOf(compact) >= 0) return false;
                return !forbiddenPrefix.test(compact);
            }
            var weakCandidates = new Set();
            for (var i = 0; i < cleaned.length; i++) {
                var candidate = '';
                var header = cleaned[i].match(/^([^\d:：]{2,24}?)\s*[（(]?(\d{8,12})[）)]?${'$'}/);
                if (header && isValidProfilePrefix(header[1])) {
                    candidate = header[2];
                } else {
                    var previous = cleaned[i - 1] || '';
                    if (/^[^\d:：]{2,24}${'$'}/.test(previous) && isValidProfilePrefix(previous)) {
                        var splitMatch = cleaned[i].match(idOnly);
                        if (splitMatch) candidate = splitMatch[1];
                    }
                }
                if (!candidate) continue;

                var fields = new Set();
                for (var j = i + 1; j <= Math.min(cleaned.length - 1, i + 12); j++) {
                    var field = cleaned[j].match(/^(年\s*级|学\s*院|专\s*业|班\s*级)\s*(?:[:：]|${'$'})/);
                    if (field) fields.add(field[1].replace(/\s+/g, ''));
                }
                if (fields.size >= 2 && (fields.has('年级') || fields.has('专业') || fields.has('班级'))) {
                    weakCandidates.add(candidate);
                }
            }
            if (weakCandidates.size === 1) {
                return weakCandidates.values().next().value;
            }
            return '';
        }
    """.trimIndent().prependIndent("            ")

    /**
     * Extracts the school-certified second-class credit summary from
     * `https://xg.sit.edu.cn/dektxf/xfqktj` by checking strict origin + route path
     * and reading the rendered key-value summary fields cleanly from the DOM.
     */
    val fetchSecondClassSummaryAsync: String = """
        (function() {
$secondClassStudentIdExtractor
            if (window.location.origin !== 'https://xg.sit.edu.cn') {
                window.KeJianBridge.onError('second_class_summary', '请先打开「学工系统」并进入「第二课堂学分情况」页后再同步');
                return;
            }
            var pathname = (window.location.pathname || '').replace(/\/+${'$'}/, '');
            if (pathname !== '/dektxf/xfqktj' && pathname.indexOf('/dektxf/xfqktj/') !== 0) {
                window.KeJianBridge.onError('second_class_summary', '请先进入学工系统「第二课堂学分情况」页后再同步');
                return;
            }
            try {
                var bodyText = (document.body && (document.body.innerText || document.body.textContent)) || '';
                var rawLines = bodyText.split(/\r?\n/).map(function(s) { return s.trim(); }).filter(function(s) { return s.length > 0; });
                var fields = {};
                for (var i = 0; i < rawLines.length; i++) {
                    var line = rawLines[i];
                    var colonIdx = line.indexOf('：');
                    if (colonIdx < 0) colonIdx = line.indexOf(':');
                    if (colonIdx > 0) {
                        var k = line.substring(0, colonIdx).trim();
                        var v = line.substring(colonIdx + 1).trim();
                        if (!v && i + 1 < rawLines.length) {
                            var nextLine = rawLines[i + 1];
                            if (/^\d+(?:\.\d{1,2})?${'$'}/.test(nextLine)) {
                                v = nextLine;
                            }
                        }
                        if (k && v && !(k in fields)) {
                            fields[k] = v;
                        }
                    }
                }
                if (Object.keys(fields).length === 0) {
                    var cells = document.querySelectorAll('table tr');
                    for (var r = 0; r < cells.length; r++) {
                        var ths = cells[r].querySelectorAll('th, td');
                        if (ths.length >= 2) {
                            var key = (ths[0].innerText || ths[0].textContent || '').replace(/[：:]${'$'}/, '').trim();
                            var val = (ths[1].innerText || ths[1].textContent || '').trim();
                            if (key && val && !(key in fields)) fields[key] = val;
                        }
                    }
                }
                window.KeJianBridge.onResult('second_class_summary', JSON.stringify({
                    routePath: pathname,
                    pageTitle: document.title || '',
                    studentId: extractStudentId(rawLines),
                    fields: fields,
                    lines: rawLines.slice(0, 120)
                }));
            } catch (e) {
                window.KeJianBridge.onError('second_class_summary', '读取学工汇总页失败：' + String(e));
            }
        })();
    """.trimIndent()

    /**
     * Extracts certified second-class credit records from `https://xg.sit.edu.cn/apply-manage/xsrd`.
     */
    val fetchSecondClassRecordsAsync: String = """
        (function() {
$secondClassStudentIdExtractor
            if (window.location.origin !== 'https://xg.sit.edu.cn') {
                window.KeJianBridge.onError('second_class_records', '请先打开学工系统「认定明细」页后再同步');
                return;
            }
            var pathname = (window.location.pathname || '').replace(/\/+${'$'}/, '');
            if (pathname !== '/apply-manage/xsrd' && pathname.indexOf('/apply-manage/xsrd/') !== 0) {
                window.KeJianBridge.onError('second_class_records', '请先进入学工系统「第二课堂认定明细」页后再同步');
                return;
            }
            try {
                var bodyText = (document.body && (document.body.innerText || document.body.textContent)) || '';
                var rawLines = bodyText.split(/\r?\n/).map(function(s) { return s.trim(); }).filter(function(s) { return s.length > 0; });
                var items = [];
                var current = null;
                function flush() {
                    if (current && (current['活动名称'] || current['项目名称']) && current['认定学分']) {
                        items.push(current);
                    }
                    current = null;
                }
                for (var i = 0; i < rawLines.length; i++) {
                    var line = rawLines[i];
                    var sep = line.indexOf('：');
                    if (sep < 0) sep = line.indexOf(':');
                    if (sep > 0) {
                        var k = line.substring(0, sep).trim();
                        var v = line.substring(sep + 1).trim();
                        if (k === '项目名称' || (k === '活动名称' && current && current['活动名称'])) {
                            flush();
                        }
                        if (!current) current = {};
                        if (!v && i + 1 < rawLines.length) {
                            var nxt = rawLines[i + 1];
                            if (nxt.indexOf('：') < 0 && nxt.indexOf(':') < 0 && nxt !== '查看') {
                                v = nxt;
                                i++;
                            }
                        }
                        if (k && v) {
                            if (k === '活动名称' && i + 1 < rawLines.length) {
                                var cont = rawLines[i + 1];
                                if (cont.length <= 24 && cont.indexOf('：') < 0 && cont.indexOf(':') < 0 && cont !== '查看') {
                                    v = v + cont;
                                    i++;
                                }
                            }
                            current[k] = v;
                        }
                        if (k === '创建时间') {
                            flush();
                        }
                    }
                }
                flush();
                var totalMatch = bodyText.match(/共\s*(\d+)\s*条/);
                var reportedTotal = totalMatch ? parseInt(totalMatch[1], 10) : null;
                var hasMore = bodyText.indexOf('加载更多') >= 0 || bodyText.indexOf('下一页') >= 0;
                var status = (reportedTotal != null && items.length < reportedTotal) || hasMore ? 'PARTIAL' : 'COMPLETE';
                window.KeJianBridge.onResult('second_class_records', JSON.stringify({
                    routePath: pathname,
                    studentId: extractStudentId(rawLines),
                    status: status,
                    reportedTotal: reportedTotal,
                    items: items
                }));
            } catch (e) {
                window.KeJianBridge.onError('second_class_records', '读取认定明细失败：' + String(e));
            }
        })();
    """.trimIndent()

    private val secondClassActivityCompleteness = """
        function activityListHint(line) {
            if (/^(?:暂无数据|暂无记录|暂无活动|暂无报名记录)${'$'}/.test(line)) return 'empty';
            if (/^(?:正在|数据|列表)?加载中[.。…]*${'$'}/.test(line)) return 'loading';
            if (/^(?:没有更多|已全部加载|下一页|点击加载更多|加载更多|活动信息)${'$'}/.test(line)) return 'control';
            var match = line.match(/^(?:共|总计|合计)\s*[:：]?\s*(\d+)\s*条(?:记录|数据)?(?:${'$'}|[\s，,])/);
            return match ? Number(match[1]) : null;
        }
        function activityListIncomplete(lines, count) {
            var confirmedEmpty = false;
            for (var i = 0; i < lines.length; i++) {
                var hint = activityListHint(lines[i]);
                if (hint === 'loading' || (typeof hint === 'number' && hint !== count)) return true;
                if (hint === 'empty' || hint === 0) confirmedEmpty = true;
            }
            // The list header is rendered before the data. Never let a bare header authorize replacement.
            return count === 0 ? !confirmedEmpty : confirmedEmpty;
        }
    """.trimIndent().prependIndent("            ")

    /**
     * Extracts applied campus activities (and open "查看" detail popup with exact time/location/review status)
     * from `https://xg.sit.edu.cn/apply-manage/group/xshd`.
     */
    val fetchAppliedActivitiesAsync: String = """
        (function() {
$secondClassStudentIdExtractor
$secondClassActivityCompleteness
            if (window.location.origin !== 'https://xg.sit.edu.cn') {
                window.KeJianBridge.onError('campus_activities', '请先打开学工系统「报名结果查询」页后再同步');
                return;
            }
            var pathname = (window.location.pathname || '').replace(/\/+${'$'}/, '');
            if (pathname !== '/apply-manage/group/xshd' && pathname.indexOf('/apply-manage/group/xshd/') !== 0) {
                window.KeJianBridge.onError('campus_activities', '请先进入学工系统「报名结果查询」页后再同步');
                return;
            }
            try {
                var bodyText = (document.body && (document.body.innerText || document.body.textContent)) || '';
                var rawLines = bodyText.split(/\r?\n/).map(function(s) { return s.trim(); }).filter(function(s) { return s.length > 0; });
                var detailObj = null;
                var detailKeys = ['活动名称', '主办方', '活动时间', '活动地点', '学分大类', '学分类别', '所属项目', '审核状态', '学年', '学期'];
                var detailIdx = rawLines.indexOf('活动信息');
                if (detailIdx >= 0) {
                    detailObj = {};
                    for (var d = detailIdx + 1; d < rawLines.length; d++) {
                        var dl = rawLines[d];
                        var dsep = dl.indexOf('：');
                        if (dsep < 0) dsep = dl.indexOf(':');
                        if (dsep > 0) {
                            var dk = dl.substring(0, dsep).trim();
                            var dv = dl.substring(dsep + 1).trim();
                            if (dk && dv) detailObj[dk] = dv;
                        } else if (detailKeys.indexOf(dl) >= 0 && d + 1 < rawLines.length) {
                            detailObj[dl] = rawLines[d + 1];
                            d++;
                        }
                    }
                    if (!detailObj['活动名称']) detailObj = null;
                }

                var items = [];
                var current = null;
                function flush() {
                    if (current && current['活动名称']) {
                        items.push(current);
                    }
                    current = null;
                }
                for (var i = 0; i < rawLines.length; i++) {
                    var line = rawLines[i];
                    if (line === '活动信息') break;
                    var sep = line.indexOf('：');
                    if (sep < 0) sep = line.indexOf(':');
                    if (sep > 0) {
                        var k = line.substring(0, sep).trim();
                        var v = line.substring(sep + 1).trim();
                        if (k === '学院' && current && current['活动名称']) flush();
                        if (!current) current = {};
                        if (k === '活动名称' && i + 1 < rawLines.length) {
                            var cont = rawLines[i + 1];
                            if (cont.length <= 24 && cont.indexOf('：') < 0 && cont.indexOf(':') < 0 && cont !== '查看' && activityListHint(cont) === null) {
                                v = v + cont;
                            }
                        }
                        if (k && v) current[k] = v;
                        if (k === '创建时间') flush();
                    }
                }
                flush();

                if (detailObj) {
                    var merged = false;
                    for (var m = 0; m < items.length; m++) {
                        if (items[m]['活动名称'] === detailObj['活动名称']) {
                            for (var key in detailObj) {
                                if (detailObj[key]) items[m][key] = detailObj[key];
                            }
                            merged = true;
                            break;
                        }
                    }
                    if (!merged) items.unshift(detailObj);
                }

                var listLines = detailIdx < 0 ? rawLines : rawLines.slice(0, detailIdx);
                var hasMore = activityListIncomplete(listLines, items.length) ||
                    bodyText.indexOf('加载更多') >= 0 || bodyText.indexOf('下一页') >= 0;
                if (!items.length && hasMore) {
                    window.KeJianBridge.onError('campus_activities', '报名列表尚未加载完整，请稍后重试');
                    return;
                }
                window.KeJianBridge.onResult('campus_activities', JSON.stringify({
                    routePath: pathname,
                    studentId: extractStudentId(listLines),
                    status: hasMore ? 'PARTIAL' : 'COMPLETE',
                    hasDetailPopup: detailObj != null,
                    items: items
                }));
            } catch (e) {
                window.KeJianBridge.onError('campus_activities', '读取已报名活动失败：' + String(e));
            }
        })();
    """.trimIndent()

    /**
     * One-click full sync from ANY logged-in page on `https://xg.sit.edu.cn`:
     * sequentially loads the summary, certified records, and applied activities pages
     * inside a hidden same-origin iframe, and automatically opens each activity's "查看"
     * detail popup (up to 15 items) to extract exact `活动时间`, `活动地点`, and `审核状态`.
     */
    val fetchSecondClassAllAsync: String = """
        (function() {
$secondClassStudentIdExtractor
$secondClassActivityCompleteness
            if (window.location.origin !== 'https://xg.sit.edu.cn') {
                window.KeJianBridge.onError('second_class_all', '请先打开「学工系统」并完成登录后再点同步');
                return;
            }
            var SUMMARY_URL = 'https://xg.sit.edu.cn/dektxf/xfqktj?fwid=1FB1007C735D4516E06590EA73144BDF&redirect=%2F';
            var RECORDS_URL = 'https://xg.sit.edu.cn/apply-manage/xsrd?fwid=1FA2516EEB3F5AD2E06590EA73144BDF&redirect=%2F';
            var ACTIVITIES_URL = 'https://xg.sit.edu.cn/apply-manage/group/xshd?fwid=E1AAF038A14D1B3AE0534B1D470A5CF2&redirect=%2F';

            function sleep(ms) {
                if (!syncActive()) return Promise.reject(new Error('cancelled'));
                return new Promise(function(resolve) { setTimeout(resolve, ms); });
            }
            function readLines(doc) {
                var txt = (doc && doc.body && (doc.body.innerText || doc.body.textContent)) || '';
                return {
                    text: txt,
                    lines: txt.split(/\r?\n/).map(function(s) { return s.trim(); }).filter(function(s) { return s.length > 0; })
                };
            }
            function parseSummaryDoc(doc) {
                var r = readLines(doc);
                var fields = {};
                for (var i = 0; i < r.lines.length; i++) {
                    var line = r.lines[i];
                    var sep = line.indexOf('：');
                    if (sep < 0) sep = line.indexOf(':');
                    if (sep > 0) {
                        var k = line.substring(0, sep).trim();
                        var v = line.substring(sep + 1).trim();
                        if (!v && i + 1 < r.lines.length && /^\d+(?:\.\d{1,2})?${'$'}/.test(r.lines[i + 1])) {
                            v = r.lines[i + 1];
                        }
                        if (k && v && !(k in fields)) fields[k] = v;
                    }
                }
                return {
                    routePath: doc.location.pathname,
                    studentId: extractStudentId(r.lines),
                    fields: fields,
                    lines: r.lines.slice(0, 120)
                };
            }
            function parseRecordsDoc(doc) {
                var r = readLines(doc);
                var items = [];
                var current = null;
                function flush() {
                    if (current && (current['活动名称'] || current['项目名称']) && current['认定学分']) items.push(current);
                    current = null;
                }
                for (var i = 0; i < r.lines.length; i++) {
                    var line = r.lines[i];
                    var sep = line.indexOf('：');
                    if (sep < 0) sep = line.indexOf(':');
                    if (sep > 0) {
                        var k = line.substring(0, sep).trim();
                        var v = line.substring(sep + 1).trim();
                        if (k === '项目名称' || (k === '活动名称' && current && current['活动名称'])) flush();
                        if (!current) current = {};
                        if (!v && i + 1 < r.lines.length && r.lines[i + 1].indexOf('：') < 0 && r.lines[i + 1].indexOf(':') < 0 && r.lines[i + 1] !== '查看') {
                            v = r.lines[i + 1];
                            i++;
                        }
                        if (k && v) {
                            if (k === '活动名称' && i + 1 < r.lines.length) {
                                var cont = r.lines[i + 1];
                                if (cont.length <= 24 && cont.indexOf('：') < 0 && cont.indexOf(':') < 0 && cont !== '查看') {
                                    v = v + cont;
                                    i++;
                                }
                            }
                            current[k] = v;
                        }
                        if (k === '创建时间') flush();
                    }
                }
                flush();
                var totalMatch = r.text.match(/共\s*(\d+)\s*条/);
                var reportedTotal = totalMatch ? parseInt(totalMatch[1], 10) : null;
                var hasNext = !!findEnabledNextControl(doc);
                return {
                    routePath: doc.location.pathname,
                    studentId: extractStudentId(r.lines),
                    status: (reportedTotal != null && items.length < reportedTotal) || hasNext ? 'PARTIAL' : 'COMPLETE',
                    reportedTotal: reportedTotal,
                    items: items
                };
            }
            function isControlDisabled(el) {
                if (!el) return true;
                var cur = el;
                for (var depth = 0; depth < 3 && cur; depth++) {
                    if (cur.disabled === true) return true;
                    if (cur.getAttribute && (cur.getAttribute('disabled') !== null || cur.getAttribute('aria-disabled') === 'true')) return true;
                    var cls = (typeof cur.className === 'string' ? cur.className : '').toLowerCase();
                    if (cls.indexOf('disabled') >= 0 || cls.indexOf('is-disabled') >= 0) return true;
                    cur = cur.parentElement;
                }
                return false;
            }
            function findEnabledNextControl(doc) {
                if (!doc) return null;
                var selectorList = ['.btn-next', '.ant-pagination-next', '.van-pagination__next', '.el-pagination .btn-next'];
                for (var s = 0; s < selectorList.length; s++) {
                    var el = doc.querySelector(selectorList[s]);
                    if (el && !isControlDisabled(el)) return el;
                }
                var candidates = doc.querySelectorAll('button, a, span, div, li');
                for (var i = 0; i < candidates.length; i++) {
                    var node = candidates[i];
                    if (node.children && node.children.length > 1) continue;
                    var txt = (node.innerText || node.textContent || '').trim();
                    if (txt === '下一页' || txt === '加载更多' || txt === '点击加载更多') {
                        if (!isControlDisabled(node)) return node;
                    }
                }
                return null;
            }
            function recordItemKey(item) {
                var idVal = item['schoolRecordId'] || item['recordId'] || item['id'] || item['记录编号'] || item['活动编号'] || item['编号'] || '';
                if (idVal) return 'id:' + String(idVal).trim();
                return [
                    item['活动名称'] || '',
                    item['项目名称'] || '',
                    item['认定学分'] || '',
                    item['创建时间'] || '',
                    item['学年'] || '',
                    item['学期'] || '',
                    item['学分类别'] || ''
                ].join('|');
            }
            function triggerListScroll(doc) {
                var didScroll = false;
                try {
                    var win = doc.defaultView;
                    if (win && doc.body && doc.body.scrollHeight > (win.innerHeight || 0)) {
                        win.scrollTo(0, doc.body.scrollHeight);
                        didScroll = true;
                    }
                    if (doc.documentElement && doc.documentElement.scrollHeight > doc.documentElement.clientHeight) {
                        doc.documentElement.scrollTop = doc.documentElement.scrollHeight;
                        didScroll = true;
                    }
                    var scrollers = doc.querySelectorAll('.van-list, .el-table__body-wrapper, .scroll-container, main, section');
                    for (var i = 0; i < scrollers.length; i++) {
                        if (scrollers[i].scrollHeight > scrollers[i].clientHeight + 4) {
                            scrollers[i].scrollTop = scrollers[i].scrollHeight;
                            didScroll = true;
                        }
                    }
                } catch (_) {}
                return didScroll;
            }
            async function collectAllRecords(doc, recordsDeadlineMs) {
                var first = parseRecordsDoc(doc);
                var allItems = [];
                var seen = {};
                function mergeItems(list) {
                    var added = 0;
                    for (var i = 0; i < list.length; i++) {
                        var k = recordItemKey(list[i]);
                        if (!seen[k]) {
                            seen[k] = true;
                            allItems.push(list[i]);
                            added++;
                        }
                    }
                    return added;
                }
                mergeItems(first.items || []);
                var reportedTotal = first.reportedTotal;
                var studentId = first.studentId || '';
                var prevSig = (first.items || []).map(recordItemKey).join(';;');
                var timedOutOnNext = false;
                var accountMismatch = false;
                var confirmedEnd = false;
                var MAX_PAGES = 15;

                for (var page = 1; page < MAX_PAGES; page++) {
                    if (loadFailure()) { timedOutOnNext = true; break; }
                    if (reportedTotal != null && allItems.length >= reportedTotal) {
                        confirmedEnd = true;
                        break;
                    }
                    var nextBtn = findEnabledNextControl(doc);
                    var rawNow = (doc.body && doc.body.innerText) || '';
                    var reachedEndText = rawNow.indexOf('没有更多') >= 0 || rawNow.indexOf('暂无数据') >= 0 || rawNow.indexOf('暂无记录') >= 0 || rawNow.indexOf('已全部加载') >= 0;
                    if (!nextBtn && reachedEndText) {
                        confirmedEnd = true;
                        break;
                    }
                    var remainingBudget = recordsDeadlineMs - Date.now();
                    if (remainingBudget < 800) {
                        timedOutOnNext = true;
                        break;
                    }

                    var usedScroll = false;
                    if (nextBtn) {
                        try { nextBtn.click(); } catch (_) { timedOutOnNext = true; break; }
                    } else {
                        usedScroll = true;
                        triggerListScroll(doc);
                    }

                    var pageLoaded = false;
                    var perPageLimit = Math.min(usedScroll ? 2800 : 4500, remainingBudget);
                    var waitStart = Date.now();
                    while (Date.now() - waitStart < perPageLimit) {
                        await sleep(250);
                        if (loadFailure()) break;
                        var cur = parseRecordsDoc(doc);
                        if (cur.studentId) {
                            if (studentId && cur.studentId !== studentId) {
                                accountMismatch = true;
                                break;
                            }
                            if (!studentId) studentId = cur.studentId;
                        }
                        if (reportedTotal == null && cur.reportedTotal != null) reportedTotal = cur.reportedTotal;
                        var curSig = (cur.items || []).map(recordItemKey).join(';;');
                        var curText = (doc.body && doc.body.innerText) || '';
                        if (curSig !== prevSig) {
                            mergeItems(cur.items || []);
                            prevSig = curSig;
                            pageLoaded = true;
                            break;
                        }
                        if ((curText.indexOf('没有更多') >= 0 || curText.indexOf('暂无数据') >= 0 || curText.indexOf('暂无记录') >= 0 || curText.indexOf('已全部加载') >= 0 || (reportedTotal != null && allItems.length >= reportedTotal)) && !findEnabledNextControl(doc)) {
                            confirmedEnd = true;
                            pageLoaded = true;
                            break;
                        }
                    }
                    if (accountMismatch) break;
                    if (!pageLoaded) {
                        timedOutOnNext = true;
                        break;
                    }
                }

                if (accountMismatch) {
                    return {
                        routePath: doc.location.pathname,
                        studentId: '',
                        status: 'FAILED',
                        accountMismatch: true,
                        error: '分页期间检测到学号变化，已取消本次二课同步，请确认登录账号后重试',
                        items: []
                    };
                }
                var stillHasNext = !!findEnabledNextControl(doc);
                var incompleteTotal = reportedTotal != null && allItems.length < reportedTotal;
                var endCheckText = (doc.body && doc.body.innerText) || '';
                if (!stillHasNext && !incompleteTotal && (endCheckText.indexOf('没有更多') >= 0 || endCheckText.indexOf('暂无数据') >= 0 || endCheckText.indexOf('暂无记录') >= 0 || endCheckText.indexOf('已全部加载') >= 0 || (reportedTotal != null && allItems.length >= reportedTotal))) {
                    confirmedEnd = true;
                }
                var finalStatus = (timedOutOnNext || stillHasNext || incompleteTotal || !confirmedEnd) ? 'PARTIAL' : 'COMPLETE';
                return {
                    routePath: doc.location.pathname,
                    studentId: studentId,
                    status: finalStatus,
                    reportedTotal: reportedTotal,
                    items: allItems
                };
            }
            function parseActivityDetail(lines) {
                var idx = lines.indexOf('活动信息');
                if (idx < 0) return null;
                var detailKeys = ['活动名称', '主办方', '活动时间', '活动地点', '学分大类', '学分类别', '所属项目', '审核状态', '学年', '学期'];
                var obj = {};
                for (var d = idx + 1; d < lines.length; d++) {
                    var dl = lines[d];
                    var sep = dl.indexOf('：');
                    if (sep < 0) sep = dl.indexOf(':');
                    if (sep > 0) {
                        var dk = dl.substring(0, sep).trim();
                        var dv = dl.substring(sep + 1).trim();
                        if (dk && dv) obj[dk] = dv;
                    } else if (detailKeys.indexOf(dl) >= 0 && d + 1 < lines.length) {
                        obj[dl] = lines[d + 1];
                        d++;
                    }
                }
                return obj['活动名称'] ? obj : null;
            }
            function closeDetailPopup(doc) {
                var selectors = [
                    '.van-popup__close-icon',
                    '.el-dialog__headerbtn',
                    '.el-drawer__close-btn',
                    '.ant-modal-close',
                    '.ant-drawer-close',
                    '[aria-label="Close"]',
                    '[aria-label="关闭"]'
                ];
                for (var s = 0; s < selectors.length; s++) {
                    var btn = doc.querySelector(selectors[s]);
                    if (btn) { try { btn.click(); return; } catch (_) {} }
                }
                var all = doc.querySelectorAll('i, span, button, svg');
                for (var i = 0; i < all.length; i++) {
                    var t = (all[i].innerText || all[i].textContent || '').trim();
                    if (t === '×' || t === '✕' || t === '关闭') {
                        try { all[i].click(); return; } catch (_) {}
                    }
                }
            }
            function parseActivitiesListDoc(doc) {
                var r = readLines(doc);
                var items = [];
                var current = null;
                function flush() {
                    if (current && current['活动名称']) items.push(current);
                    current = null;
                }
                for (var i = 0; i < r.lines.length; i++) {
                    var line = r.lines[i];
                    if (line === '活动信息') break;
                    var sep = line.indexOf('：');
                    if (sep < 0) sep = line.indexOf(':');
                    if (sep > 0) {
                        var k = line.substring(0, sep).trim();
                        var v = line.substring(sep + 1).trim();
                        if (k === '学院' && current && current['活动名称']) flush();
                        if (!current) current = {};
                        if (k === '活动名称' && i + 1 < r.lines.length) {
                            var cont = r.lines[i + 1];
                            if (cont.length <= 24 && cont.indexOf('：') < 0 && cont.indexOf(':') < 0 && cont !== '查看' && activityListHint(cont) === null) {
                                v = v + cont;
                                i++;
                            }
                        }
                        if (k && v) current[k] = v;
                        if (k === '创建时间') flush();
                    }
                }
                flush();
                var detailIdx = r.lines.indexOf('活动信息');
                var headerLines = detailIdx < 0 ? r.lines : r.lines.slice(0, detailIdx);
                return {
                    routePath: doc.location.pathname,
                    studentId: extractStudentId(headerLines),
                    status: activityListIncomplete(headerLines, items.length) || findEnabledNextControl(doc) ? 'PARTIAL' : 'COMPLETE',
                    items: items
                };
            }
            async function enrichActivitiesWithDetails(doc, actPayload, deadlineMs) {
                if (readLines(doc).lines.indexOf('活动信息') >= 0) {
                    closeDetailPopup(doc);
                    await sleep(180);
                }
                var viewBtns = [];
                var candidates = doc.querySelectorAll('a, button, span, div');
                for (var i = 0; i < candidates.length; i++) {
                    var el = candidates[i];
                    if (el.children && el.children.length > 0) continue;
                    var txt = (el.innerText || el.textContent || '').trim();
                    if (txt === '查看') viewBtns.push(el);
                }
                var limit = Math.min(viewBtns.length, 15);
                var lastDetailSig = '';
                for (var idx = 0; idx < limit; idx++) {
                    if (deadlineMs && Date.now() >= deadlineMs) break;
                    try {
                        viewBtns[idx].click();
                        var detail = null;
                        for (var t = 0; t < 10; t++) {
                            await sleep(220);
                            var cur = readLines(doc);
                            var parsed = parseActivityDetail(cur.lines);
                            if (parsed) {
                                var sig = (parsed['活动名称'] || '') + '|' + (parsed['活动时间'] || '');
                                if (sig !== lastDetailSig || idx === 0) {
                                    detail = parsed;
                                    lastDetailSig = sig;
                                    break;
                                }
                            }
                        }
                        if (detail) {
                            var matched = false;
                            if (idx < actPayload.items.length && actPayload.items[idx]['活动名称'] === detail['活动名称']) {
                                for (var key0 in detail) {
                                    if (detail[key0]) actPayload.items[idx][key0] = detail[key0];
                                }
                                matched = true;
                            } else {
                                var titleMatches = [];
                                for (var m = 0; m < actPayload.items.length; m++) {
                                    if (actPayload.items[m]['活动名称'] === detail['活动名称']) {
                                        titleMatches.push(m);
                                    }
                                }
                                if (titleMatches.length === 1) {
                                    var targetIdx = titleMatches[0];
                                    for (var key in detail) {
                                        if (detail[key]) actPayload.items[targetIdx][key] = detail[key];
                                    }
                                    matched = true;
                                }
                            }
                            if (!matched) {
                                var duplicateExists = false;
                                for (var dIdx = 0; dIdx < actPayload.items.length; dIdx++) {
                                    if (actPayload.items[dIdx]['活动名称'] === detail['活动名称'] &&
                                        (actPayload.items[dIdx]['活动时间'] || '') === (detail['活动时间'] || '')) {
                                        duplicateExists = true;
                                        break;
                                    }
                                }
                                if (!duplicateExists) actPayload.items.push(detail);
                            }
                        }
                        closeDetailPopup(doc);
                        await sleep(180);
                    } catch (_) {}
                }
                return actPayload;
            }

            var frame = null;
            function loadFailure() {
                if (!syncActive()) return 'cancelled';
                if (navigator.onLine === false) return 'network';
                return frame && frame.dataset.kjFailure;
            }
            function isDocumentOnRoute(doc, targetPath) {
                if (!doc || !doc.location || doc.location.origin !== 'https://xg.sit.edu.cn') return false;
                var path = (doc.location.pathname || '').replace(/\/+${'$'}/, '');
                return path === targetPath || path.indexOf(targetPath + '/') === 0;
            }
            async function openInFrame(url, targetPath, readyCheck, timeoutMs) {
                if (!syncActive()) throw new Error('cancelled');
                if (isDocumentOnRoute(document, targetPath) && readyCheck(document)) {
                    return { doc: document, timedOut: false };
                }
                if (loadFailure()) return { doc: null, failed: true };
                if (!frame) {
                    frame = document.createElement('iframe');
                    frame.id = 'kj-xg-' + syncMarker;
                    frame.style.cssText = 'position:fixed;left:-9999px;top:0;width:420px;height:900px;opacity:0;pointer-events:none;border:0;';
                    document.body.appendChild(frame);
                }
                var prevDoc = frame.contentDocument;
                frame.src = url;
                var start = Date.now();
                while (Date.now() - start < timeoutMs) {
                    await sleep(300);
                    if (loadFailure()) return { doc: null, failed: true };
                    try {
                        var doc = frame.contentDocument;
                        if (doc !== prevDoc && isDocumentOnRoute(doc, targetPath) &&
                            doc.readyState === 'complete' && readyCheck(doc)) {
                            await sleep(250);
                            if (frame.contentDocument === doc && isDocumentOnRoute(doc, targetPath) && readyCheck(doc)) {
                                return { doc: doc, timedOut: false };
                            }
                        }
                    } catch (_) {}
                }
                return { doc: null, timedOut: true };
            }

            (async function() {
                try {
                    var globalDeadline = Date.now() + 42000;
                    if (loadFailure()) {
                        window.KeJianBridge.onError('second_class_all', 'XG_NETWORK_ERROR:学工系统网络连接中断');
                        return;
                    }
                    var summaryRes = await openInFrame(SUMMARY_URL, '/dektxf/xfqktj', function(d) {
                        var t = (d.body && d.body.innerText) || '';
                        return t.indexOf('第二课堂得分') >= 0 || t.indexOf('德育合计') >= 0 || t.indexOf('学分：') >= 0 || t.indexOf('学分:') >= 0;
                    }, 9000);
                    var summary = summaryRes.doc ? parseSummaryDoc(summaryRes.doc) : { timedOut: true };

                    var recordsRes = await openInFrame(RECORDS_URL, '/apply-manage/xsrd', function(d) {
                        var t = (d.body && d.body.innerText) || '';
                        return t.indexOf('认定学分') >= 0 || t.indexOf('暂无数据') >= 0 || t.indexOf('没有更多') >= 0;
                    }, Math.min(9000, Math.max(2000, globalDeadline - Date.now() - 12000)));
                    var records = recordsRes.doc ? await collectAllRecords(recordsRes.doc, globalDeadline - 10000) : { timedOut: true, status: 'FAILED', items: [] };
                    if (records.accountMismatch) {
                        window.KeJianBridge.onError('second_class_all', records.error);
                        return;
                    }

                    var actRes = await openInFrame(ACTIVITIES_URL, '/apply-manage/group/xshd', function(d) {
                        var list = parseActivitiesListDoc(d);
                        return list.items.length > 0 || list.status === 'COMPLETE';
                    }, Math.min(9000, Math.max(2000, globalDeadline - Date.now() - 2000)));
                    var activities = actRes.doc ? parseActivitiesListDoc(actRes.doc) : { timedOut: true, status: 'FAILED', items: [] };
                    if (actRes.doc && activities && activities.items.length > 0 && Date.now() < globalDeadline - 1500) {
                        activities = await enrichActivitiesWithDetails(actRes.doc, activities, globalDeadline - 1000);
                    }

                    // Keep earlier confirmed sections even if the remaining frames lose connectivity.
                    if (loadFailure() && !summaryRes.doc && !recordsRes.doc && !actRes.doc) {
                        var reason = loadFailure() === 'login'
                            ? 'XG_AUTH_EXPIRED:学工系统登录已失效或无访问权限，请重新登录'
                            : 'XG_NETWORK_ERROR:无法连接学工系统';
                        window.KeJianBridge.onError('second_class_all', reason);
                        return;
                    }
                    var sid = (summary && summary.studentId) || (records && records.studentId) ||
                        (activities && activities.studentId) || extractStudentId(readLines(document).lines) || '';
                    window.KeJianBridge.onResult('second_class_all', JSON.stringify({
                        studentId: sid,
                        summary: summary,
                        records: records,
                        activities: activities
                    }));
                } catch (e) {
                    window.KeJianBridge.onError('second_class_all', '一键同步第二课堂失败：' + String(e));
                } finally {
                    if (frame && frame.parentNode) {
                        try { frame.parentNode.removeChild(frame); } catch (_) {}
                    }
                }
            })();
        })();
    """.trimIndent()
}
