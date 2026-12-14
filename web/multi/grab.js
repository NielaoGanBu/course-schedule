// 「读取课表」书签的源码。测试页把它压成一行 javascript: 书签，同学在学校教务页面里点它：
// - 只在同学自己的浏览器里、用同学已经登录的会话读课表，不经过任何服务器；
// - 读到的只保留课表需要的字段（课名、老师、教室、星期、节次、周次），不带姓名学号这类个人信息；
// - 西浦个人课表地址里的编号只拿来请求一次，不放进复制出来的数据；
// - 最后在页面上弹一个框，同学按「复制」，回到测试页粘贴。
(function () {
  var PAGE = '__KB_MULTI_PAGE__';
  var out = { tag: 'kb-multi-payload', v: 1, at: new Date().toISOString(), page: safeUrl(location.href), steps: [] };
  var ID = 'kb-multi-overlay';

  function safeUrl(u) {
    var s = String(u || '').split('#')[0].split('?')[0];
    return s.split('/').map(function (seg) { return seg.length > 32 ? '…' : seg; }).join('/').replace(/\d{5,}/g, '…');
  }
  function step(name, ok, info) { out.steps.push({ step: name, ok: ok, info: String(info || '').slice(0, 160) }); }
  function text(r) { return r.text(); }
  function isJson(t) { t = String(t).trim(); return t.charAt(0) === '{' || t.charAt(0) === '['; }

  function windows() {
    var list = [];
    out.blocked = 0;
    (function walk(w, depth) {
      try { w.document.documentElement; list.push(w); } catch (e) { out.blocked++; return; }
      for (var i = 0; i < w.frames.length && depth < 3; i++) walk(w.frames[i], depth + 1);
    })(window, 0);
    out.frames = list.length;
    return list;
  }

  // ---------------------------------------------------------------- 弹框

  function show(extra) {
    var old = document.getElementById(ID);
    if (old) old.parentNode.removeChild(old);
    var json = JSON.stringify(out);
    var box = document.createElement('div');
    box.id = ID;
    box.style.cssText = 'position:fixed;inset:0;z-index:2147483647;background:rgba(0,0,0,.45);display:flex;align-items:center;justify-content:center;padding:16px;font:15px/1.5 -apple-system,BlinkMacSystemFont,"PingFang SC","Microsoft YaHei",sans-serif;';
    var card = document.createElement('div');
    card.style.cssText = 'background:#fff;color:#111;border-radius:16px;max-width:440px;width:100%;padding:18px;box-shadow:0 10px 40px rgba(0,0,0,.3);';
    function el(tag, txt, css) { var e = document.createElement(tag); if (txt) e.textContent = txt; if (css) e.style.cssText = css; card.appendChild(e); return e; }
    el('div', '课表 多校测试版 · 读取课表', 'font-weight:700;font-size:16px;margin-bottom:6px;');
    var ok = !out.error;
    el('div', ok ? '已读到课表数据。按「复制」，回到测试页粘贴；也可以直接点「打开测试页导入」。' : '没读到课表：' + out.error,
      'color:' + (ok ? '#333' : '#c4242a') + ';margin-bottom:10px;');
    if (extra) extra(card, el);
    var ta = el('textarea', '', 'width:100%;height:90px;font:12px/1.4 ui-monospace,Menlo,monospace;border:1px solid #ddd;border-radius:8px;padding:6px;box-sizing:border-box;');
    ta.value = json;
    ta.readOnly = true;
    var row = el('div', '', 'display:flex;gap:8px;flex-wrap:wrap;margin-top:10px;');
    function button(label, primary, fn) {
      var b = document.createElement('button');
      b.type = 'button';
      b.textContent = label;
      b.style.cssText = 'flex:1;min-width:120px;height:40px;border-radius:10px;font:inherit;font-weight:600;cursor:pointer;border:1px solid ' + (primary ? '#111' : '#ccc') + ';background:' + (primary ? '#111' : '#fff') + ';color:' + (primary ? '#fff' : '#111') + ';';
      b.onclick = function () { fn(b); };
      row.appendChild(b);
      return b;
    }
    button('复制', true, function (b) {
      function fallback() { ta.focus(); ta.select(); ta.setSelectionRange(0, json.length); try { document.execCommand('copy'); } catch (e) {} b.textContent = '已复制'; }
      if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(json).then(function () { b.textContent = '已复制'; }, fallback);
      else fallback();
    });
    if (PAGE.indexOf('http') === 0 && json.length < 300000) {
      button('打开测试页导入', false, function () { window.open(PAGE + '#import=' + encodeURIComponent(json), '_blank'); });
    }
    button('关闭', false, function () { box.parentNode.removeChild(box); });
    box.appendChild(card);
    document.body.appendChild(box);
  }

  function fail(msg) { out.error = msg; show(); }

  // ---------------------------------------------------------------- 正方

  function zhengfang() {
    out.sys = 'zhengfang';
    var base = location.href.split('/jwglxt')[0] + '/jwglxt';
    var post = function (path, body) {
      return fetch(base + path, { method: 'POST', credentials: 'include', headers: { 'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8', 'X-Requested-With': 'XMLHttpRequest' }, body: body });
    };
    function selected(doc, name) {
      var s = doc.querySelector('select#' + name + ',select[name="' + name + '"]');
      if (!s) return '';
      var o = s.querySelector('option[selected]') || s.options[s.selectedIndex];
      return o ? o.value : '';
    }
    var xnm, xqm;
    fetch(base + '/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default', { credentials: 'include' }).then(function (r) {
      step('打开课表查询页', r.ok, 'HTTP ' + r.status);
      return r.text();
    }).then(function (html) {
      var doc = new DOMParser().parseFromString(html, 'text/html');
      xnm = selected(doc, 'xnm');
      xqm = selected(doc, 'xqm');
      if (!/^20\d\d$/.test(xnm) || !/^\d{1,2}$/.test(xqm)) {
        var d = new Date(), m = d.getMonth() + 1;
        xnm = String(m >= 8 ? d.getFullYear() : d.getFullYear() - 1);
        xqm = m >= 8 || m === 1 ? '3' : '12';
        step('确定学期', false, '课表页里没找到学期选择，按日期推测 ' + xnm + '/' + xqm);
      } else step('确定学期', true, xnm + '/' + xqm);
      out.xnm = xnm;
      out.xqm = xqm;
      var body = 'xnm=' + xnm + '&xqm=' + xqm + '&kzlx=ck&xsdm=';
      return post('/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151', body).then(text).then(function (t) {
        if (isJson(t)) return t;
        step('读取课表接口', false, '返回的不是 JSON，换备用接口');
        return post('/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151', body).then(text);
      });
    }).then(function (t) {
      if (!isJson(t)) return fail('教务返回的不是课表数据，可能登录已过期。请重新登录教务后再点书签。');
      var raw = JSON.parse(t);
      var keep = ['kcmc', 'kch_id', 'kch', 'xm', 'jsxm', 'cdmc', 'xqmc', 'xqj', 'jcs', 'jc', 'zcd', 'xf', 'khfsmc', 'jxbmc', 'xqh_id'];
      out.kbList = (raw.kbList || []).map(function (o) { var x = {}; keep.forEach(function (k) { if (o[k] !== undefined) x[k] = o[k]; }); return x; });
      out.sjkList = (raw.sjkList || []).map(function (o) { return o.sjkcgs || o.qtkcgs || o.kcmc || ''; });
      step('读取课表接口', true, out.kbList.length + ' 条课程记录');
      var count = {}, xqh = '1', best = 0;
      out.kbList.forEach(function (o) { if (o.xqh_id) { count[o.xqh_id] = (count[o.xqh_id] || 0) + 1; if (count[o.xqh_id] > best) { best = count[o.xqh_id]; xqh = o.xqh_id; } } });
      return post('/kbcx/xskbcx_cxRjc.html?gnmkdm=N2151', 'xnm=' + xnm + '&xqm=' + xqm + '&xqh_id=' + xqh).then(text).then(function (r) {
        if (isJson(r)) {
          out.rjc = (JSON.parse(r) || []).map(function (o) { return { jcmc: o.jcmc, qssj: o.qssj, jssj: o.jssj, rsdmc: o.rsdmc }; });
          step('读取节次时间', true, out.rjc.length + ' 节');
        } else step('读取节次时间', false, '没有返回');
      }).catch(function (e) { step('读取节次时间', false, e && e.message); }).then(function () {
        return fetch(base + '/xtgl/index_cxAreaFive.html?localeKey=zh_CN&gnmkdm=index', { credentials: 'include', headers: { 'X-Requested-With': 'XMLHttpRequest' } }).then(text).then(function (h) {
          var calendar = h.replace(/<[^>]*>|&nbsp;|\s/g, '');
          out.calendarText = (calendar.match(/\d{4}[-–—]\d{4}学年第?[123一二三]学期[（(]\d{4}-\d{2}-\d{2}[至~～]\d{4}-\d{2}-\d{2}[）)]/g) || []).join(' ');
          step('读取校历', !!out.calendarText, out.calendarText ? '已读到' : '没有开学日期');
        }).catch(function (e) { step('读取校历', false, e && e.message); });
      }).then(function () { show(); });
    }).catch(function (e) { fail('请求教务失败（' + (e && e.message) + '）。请确认已经登录教务系统，校外可能要先连学校 VPN。'); });
  }

  // ---------------------------------------------------------------- 树维 EAMS

  function eams(list) {
    out.sys = 'eams';
    var times = [], term = '';
    list.forEach(function (w) {
      var t = w.document.body ? w.document.body.innerText || '' : '';
      (t.match(/\d{1,2}:\d{2}\s*[-~—–至]\s*\d{1,2}:\d{2}/g) || []).slice(0, 40).forEach(function (x) { times.push(x); });
      if (!term) term = (t.match(/\d{4}-\d{4}\s*学年\s*(?:度)?\s*(?:第?\s*[1-3一二三]\s*学期|[春秋夏]季?学期)/) || [''])[0];
    });
    out.times = times;
    out.termText = term;
    step('确定学期', !!term, term || '页面里没写学期');
    for (var i = 0; i < list.length; i++) {
      var w = list[i];
      for (var k = 0; k < 6; k++) {
        var t = w['table' + k];
        if (t && t.activities && t.activities.length) {
          var uc = typeof w.unitCount === 'number' ? w.unitCount : t.unitCounts ? Math.round(t.unitCounts / 7) : Math.round(t.activities.length / 7);
          var cells = [];
          for (var a = 0; a < t.activities.length; a++) {
            var acts = t.activities[a];
            if (!acts || !acts.length) continue;
            var list2 = [];
            for (var j = 0; j < acts.length; j++) {
              var x = acts[j] || {};
              list2.push({ courseName: String(x.courseName || ''), teacherName: String(x.teacherName || ''), roomName: String(x.roomName || ''), vaildWeeks: String(x.vaildWeeks || x.validWeeks || '') });
            }
            cells.push({ i: a, acts: list2 });
          }
          out.live = { unitCount: uc, cells: cells };
          step('读取课表对象', true, cells.length + ' 个有课的格子');
          return show();
        }
      }
    }
    var scripts = [];
    list.forEach(function (w) {
      [].forEach.call(w.document.scripts, function (s) { if (s.textContent.indexOf('TaskActivity') >= 0) scripts.push(s.textContent); });
    });
    if (!scripts.length) return fail('当前页面里没找到课表。请在教务里打开「我的课表」，等课表显示出来再点书签。');
    out.scripts = scripts.join('\n').slice(0, 1500000);
    step('读取课表脚本', true, scripts.length + ' 段');
    show();
  }

  // ---------------------------------------------------------------- 强智

  function qiangzhi(doc) {
    out.sys = 'qiangzhi';
    var sel = doc.getElementById('xnxq01id');
    out.termValue = sel ? sel.value : '';
    var first = doc.querySelector('div.kbcontent');
    var table = doc.getElementById('kbtable') || doc.getElementById('timetable') || (first && first.closest('table'));
    if (!table) return fail('当前页面里没找到课表。请打开「学期理论课表」，等课表显示出来再点书签。');
    var parser = new DOMParser();
    out.rows = [];
    [].forEach.call(table.rows, function (tr) {
      var cells = tr.cells;
      var texts = [].map.call(cells, function (c) { return (c.innerText || c.textContent || '').trim(); });
      if (!out.header && texts.filter(function (t) { return /星期|^周[一二三四五六日天]/.test(t); }).length >= 5) { out.header = texts; return; }
      if (cells.length < 6) return;
      var row = { label: texts[0], cells: [] };
      for (var c = 1; c < cells.length; c++) {
        var blocks = [];
        [].forEach.call(cells[c].querySelectorAll('div.kbcontent'), function (div) {
          div.innerHTML.split(/-{5,}/).forEach(function (piece) {
            var d = parser.parseFromString('<body>' + piece.replace(/<br\s*\/?>/gi, '\n') + '</body>', 'text/html');
            var fonts = {};
            [].forEach.call(d.querySelectorAll('font[title]'), function (f) { fonts[f.getAttribute('title')] = f.textContent.replace(/\s+/g, ' ').trim(); });
            var lines = d.body.textContent.split('\n').map(function (l) { return l.trim(); }).filter(Boolean);
            if (lines.length) blocks.push({ lines: lines, fonts: fonts });
          });
        });
        row.cells.push(blocks);
      }
      out.rows.push(row);
    });
    step('读取课表表格', true, out.rows.length + ' 行');
    show();
  }

  // ---------------------------------------------------------------- 西浦

  var HASH = /(?:timetableplus\.xjtlu\.edu\.cn\/pt\/?#\/|\/pt\/?#\/|\/enrollment\/hash\/)([0-9a-fA-F]{64})(?![0-9a-fA-F])/;

  function xjtlu(list) {
    out.sys = 'timetableplus';
    var hash = '';
    var sources = [location.href];
    list.forEach(function (w) {
      sources.push(w.location.href);
      [].forEach.call(w.document.querySelectorAll('iframe,frame,a'), function (f) { sources.push(f.src || f.href || ''); });
      sources.push(w.document.documentElement.outerHTML);
    });
    for (var i = 0; i < sources.length && !hash; i++) {
      var m = HASH.exec(String(sources[i]).replace(/\\\//g, '/'));
      if (m) hash = m[1].toLowerCase();
    }
    if (!hash) return fail('还没找到你的个人课表。请先登录 e-Bridge，打开「My Personal Class Timetable」，等课表显示出来再点书签。');
    step('找个人课表', true, '找到个人课表编号（不复制、不保存）');
    var onPlus = location.hostname === 'timetableplus.xjtlu.edu.cn';
    var api = (onPlus ? '' : 'https://timetableplus.xjtlu.edu.cn') + '/ptapi/api/enrollment/hash/' + hash + '/activity';
    function get(url) { return fetch(url, { credentials: onPlus ? 'include' : 'omit', headers: { Accept: 'application/json' } }).then(function (r) { step('读取西浦课表接口', r.ok, 'HTTP ' + r.status); return r.text(); }); }
    get(api + '?start=1&end=20').then(function (t) {
      return isJson(t) && JSON.parse(t) instanceof Array ? t : get(api);
    }).then(function (t) {
      var arr = isJson(t) ? JSON.parse(t) : null;
      if (!(arr instanceof Array)) arr = arr && (arr.data || arr.activities || arr.result);
      if (!(arr instanceof Array)) return fail('西浦课表接口返回的不是课表数据。请刷新课表页后再点书签。');
      var keep = ['moduleId', 'moduleCode', 'moduleName', 'moduleTitle', 'activityType', 'activityName', 'staff', 'staffName', 'location', 'weekPattern', 'scheduledDay', 'startTime', 'endTime'];
      out.activities = arr.map(function (o) { var x = {}; keep.forEach(function (k) { if (o[k] !== undefined && o[k] !== null) x[k] = o[k]; }); return x; });
      step('整理课表', true, out.activities.length + ' 条');
      show();
    }).catch(function (e) {
      if (onPlus) return fail('读取西浦课表接口失败（' + (e && e.message) + '）。请刷新页面后再试。');
      step('读取西浦课表接口', false, '在 e-Bridge 页面里不能直接读，需要先打开个人课表页');
      out.error = '需要先打开你的个人课表页。点下面「打开个人课表页」，等课表出来后再点一次书签。';
      show(function (card, el) {
        var b = el('button', '打开个人课表页', 'width:100%;height:40px;border-radius:10px;border:1px solid #111;background:#111;color:#fff;font:inherit;font-weight:600;margin-bottom:10px;');
        b.onclick = function () { location.href = 'https://timetableplus.xjtlu.edu.cn/pt/#/' + hash; };
      });
    });
  }

  // ---------------------------------------------------------------- 认系统

  try {
    var list = windows();
    var host = location.hostname;
    var html = list.map(function (w) { return w.document.documentElement.outerHTML.slice(0, 2000000); }).join('\n');
    if (/(^|\.)xjtlu\.edu\.cn$/.test(host) || HASH.test(html)) return xjtlu(list);
    if (location.href.indexOf('/jwglxt') >= 0) return zhengfang();
    var live = list.some(function (w) { for (var k = 0; k < 6; k++) { var t = w['table' + k]; if (t && t.activities) return true; } return false; });
    if (live || html.indexOf('TaskActivity') >= 0) return eams(list);
    for (var i = 0; i < list.length; i++) {
      var d = list[i].document;
      if (d.querySelector('div.kbcontent') || d.getElementById('kbtable')) return qiangzhi(d);
    }
    if (/eams|\.action/.test(location.href)) return fail('这是树维教务，但当前页面里没有课表。请打开「我的课表」，等课表显示出来再点书签。');
    if (/jsxsd/.test(location.href)) return fail('这是强智教务，但当前页面里没有课表。请打开「学期理论课表」，等课表显示出来再点书签。');
    fail('没认出这是哪所学校的课表页。请在学校教务系统里登录后再点书签。');
  } catch (e) {
    fail('书签运行出错：' + (e && e.message));
  }
})();
