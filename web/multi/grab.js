// 「读取课表」书签的源码。测试页把它压成一行 javascript: 书签，同学在学校教务页面里点它：
// - 只在同学自己的浏览器里、用同学已经登录的会话读课表，不经过任何服务器；
// - 读到的只保留课表需要的字段（课名、老师、教室、星期、节次、周次），不带姓名学号这类个人信息；
// - 西浦个人课表地址里的编号只拿来请求一次，不放进复制出来的数据；
// - 最后在页面上弹一个框，同学按「复制」，回到测试页粘贴。
(function () {
  var PAGE = '__KB_MULTI_PAGE__';
  // Android 随包附带同一份采集逻辑。此模式只返回课表字段，不发请求或弹出复制框。
  var nativePage = '__KB_MODE__' === 'android';
  var out = { tag: 'kb-multi-payload', v: 1, at: new Date().toISOString(), steps: [] };
  var ID = 'kb-multi-overlay';

  function step(name, ok, info) { out.steps.push({ step: name, ok: ok, info: String(info || '').slice(0, 160) }); }
  function text(r) { if (r.ok === false) throw new Error(); return r.text(); }
  function isJson(t) { t = String(t).trim(); return t.charAt(0) === '{' || t.charAt(0) === '['; }

  function windows() {
    var list = [];
    out.blocked = 0;
    (function walk(w, depth) {
      try {
        if (list.length >= 24 || (w.document.querySelector && w.document.querySelector('input[type="password"]'))) return;
        list.push(w);
      } catch (e) { out.blocked++; return; }
      for (var i = 0; i < w.frames.length && depth < 3; i++) walk(w.frames[i], depth + 1);
    })(window, 0);
    out.frames = list.length;
    return list;
  }

  // ---------------------------------------------------------------- 弹框

  function show(extra) {
    if (nativePage) {
      if (out.sys === 'urp') return JSON.stringify({ selectCourseList: out.selectCourseList, semester: out.semester });
      if (out.rows) {
        // 仅重建强智解析器需要的行列，不复制页面属性或链接。
        function esc(value) {
          return String(value || '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').slice(0, 200);
        }
        function row(cells) { return '<tr><td>' + cells.join('</td><td>') + '</td></tr>'; }
        var header = out.header ? row(out.header.map(esc)) : '';
        var body = out.rows.map(function (r) {
          return row([esc(r.label)].concat(r.cells.map(function (blocks) {
            return blocks.map(function (b) {
              var tags = Object.keys(b.fonts).map(function (title) {
                return '<font title="' + title + '">' + esc(b.fonts[title]) + '</font>';
              });
              return '<div class="kbcontent">' + b.lines.map(esc).concat(tags).join('<br>') + '</div>';
            }).join('');
          })));
        }).join('');
        var term = out.termValue ? '<select id="xnxq01id"><option selected value="' + out.termValue + '"></option></select>' : '';
        return JSON.stringify({ table: term + '<table id="kbtable">' + header + body + '</table>' });
      }
      return JSON.stringify({ live: out.live, semesterId: out.semesterId, termText: out.termText, times: out.times });
    }
    var old = document.getElementById(ID);
    if (old) old.parentNode.removeChild(old);
    var json = JSON.stringify(out);
    var box = document.createElement('div');
    box.id = ID;
    box.style.cssText = 'position:fixed;inset:0;z-index:2147483647;background:rgba(0,0,0,.45);display:flex;align-items:center;justify-content:center;padding:16px;font:15px/1.5 -apple-system,BlinkMacSystemFont,"PingFang SC","Microsoft YaHei",sans-serif;';
    var card = document.createElement('div');
    card.style.cssText = 'background:#fff;color:#111;border-radius:16px;max-width:440px;width:100%;max-height:90vh;overflow:auto;box-sizing:border-box;padding:18px;box-shadow:0 10px 40px rgba(0,0,0,.3);';
    function el(tag, txt, css) { var e = document.createElement(tag); if (txt) e.textContent = txt; if (css) e.style.cssText = css; card.appendChild(e); return e; }
    el('div', '课表 多校测试版 · 读取课表', 'font-weight:700;font-size:16px;margin-bottom:6px;');
    var ok = !out.error;
    el('div', ok ? '已读到课表数据。按「复制」，回到测试页粘贴；也可以直接点「打开测试页导入」。' : '没读到课表：' + out.error,
      'color:' + (ok ? '#333' : '#c4242a') + ';margin-bottom:10px;');
    if (extra) extra(card, el);
    if (out.emptyTerm) {
      var close = el('button', '关闭', 'width:100%;height:40px;margin-top:8px;font:inherit;');
      close.type = 'button';
      close.onclick = function () { box.parentNode.removeChild(box); };
      box.appendChild(card);
      document.body.appendChild(box);
      return;
    }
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

  function fail(msg) { out.error = msg; return show(); }

  // ---------------------------------------------------------------- 正方

  function zhengfang() {
    out.sys = 'zhengfang';
    var base = location.origin + (location.pathname.includes('/jwglxt') ? location.pathname.split('/jwglxt')[0] : '') + '/jwglxt';
    var post = function (path, body) {
      return fetch(base + path, { method: 'POST', credentials: 'include', headers: { 'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8', 'X-Requested-With': 'XMLHttpRequest' }, body: body });
    };
    var shu = location.hostname === 'jwxt.shu.edu.cn';
    var codes = shu ? ['3', '16', '32'] : ['3', '12', '16'];
    var years, terms;
    function options(doc, name) {
      var select = doc.querySelector('select#' + name + ',select[name="' + name + '"]');
      if (!select) return [];
      var rows = select.options || [select.querySelector('option[selected]')];
      return Array.from(rows).filter(function (o) {
        return o && !o.disabled && (name === 'xnm' ? /^20\d\d$/ : /^(?:\d{1,4}|[A-Za-z]{1,3}\d{1,3}|FALL|SPRING|SUMMER)$/).test(o.value);
      }).map(function (o) {
        return { code: o.value, label: (o.textContent || o.value).trim(), selected: !!o.selected || !select.options };
      });
    }
    function pick(rows, code) {
      return rows.find(function (o) { return o.selected; }) || rows.find(function (o) { return o.code === code; }) || rows[0];
    }
    // 选项和原始标签只在当前页使用，不带入复制内容。
    function retry(year, term) {
      var prev = years.map(function (y) { return y.code; }).filter(function (y) { return y < year; }).sort().pop();
      var idx = codes.indexOf(term);
      var next = idx > 0 && terms.find(function (t) { return t.code === codes[idx - 1]; });
      if (!next && prev) next = terms.find(function (t) { return t.code === codes[1]; });
      var nextYear = idx <= 0 && prev ? prev : year;
      next = next || terms.find(function (t) { return t.code !== term; }) || terms[0];
      out.emptyTerm = true;
      out.error = year + '-' + (Number(year) + 1) + ' 学年 ' + (idx >= 0 ? '第 ' + (idx + 1) + ' 学期' : term) +
        ' 暂无已排课程，可能正值选课期。请选择其他学期重新读取。';
      return show(function (card, el) {
        function menu(label, rows, selected) {
          el('label', label, 'display:block;font-size:13px;margin-top:8px;');
          var select = el('select', '', 'width:100%;height:40px;font:inherit;color:#111;background:#fff;');
          select.setAttribute('aria-label', label);
          rows.forEach(function (item) {
            var option = document.createElement('option');
            option.value = item.code;
            option.textContent = item.label + (item.selected ? '（教务默认）' : '');
            select.appendChild(option);
          });
          select.value = selected;
          return select;
        }
        var y = menu('学年', years, nextYear);
        var t = menu('学期', terms, next.code);
        var button = el('button', '重新读取', 'width:100%;height:42px;margin-top:14px;border:0;border-radius:10px;background:#111;color:white;font:inherit;');
        button.type = 'button';
        button.onclick = function () {
          if (button.disabled || !years.some(function (o) { return o.code === y.value; }) ||
              !terms.some(function (o) { return o.code === t.value; })) return;
          button.disabled = true;
          button.textContent = '正在读取…';
          delete out.error;
          delete out.emptyTerm;
          step('切换学期', true, y.value + '/' + t.value);
          return read(y.value, t.value);
        };
      });
    }
    function networkError() { return fail('请求教务失败。请确认已经登录教务系统，校外可能要先连学校 VPN。'); }
    return fetch(base + '/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default', { credentials: 'include' }).then(function (r) {
      step('打开课表查询页', r.ok, 'HTTP ' + r.status);
      return text(r);
    }).then(function (html) {
      var doc = new DOMParser().parseFromString(html, 'text/html');
      years = options(doc, 'xnm');
      terms = options(doc, 'xqm');
      var d = new Date(), m = d.getMonth() + 1, year = m >= 8 ? d.getFullYear() : d.getFullYear() - 1;
      var found = !!(years.length && terms.length);
      if (!years.length) years = Array.from({ length: 8 }, function (_, i) {
        return { code: String(year + 1 - i), label: (year + 1 - i) + '-' + (year + 2 - i) };
      });
      if (!terms.length) terms = codes.map(function (code, i) { return { code: code, label: '第 ' + (i + 1) + ' 学期' }; });
      var xnm = pick(years, String(year)).code;
      var xqm = pick(terms, codes[m >= 8 || m === 1 ? 0 : 1]).code;
      step('确定学期', found, (found ? '' : '按日期推测 ') + xnm + '/' + xqm);
      return read(xnm, xqm);
    }).catch(networkError);

    function read(xnm, xqm) {
      out.xnm = xnm;
      out.xqm = xqm;
      var body = 'xnm=' + xnm + '&xqm=' + xqm + '&kzlx=ck&xsdm=';
      return post('/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151', body).then(text).then(function (t) {
        if (isJson(t)) return t;
        step('读取课表接口', false, '返回的不是 JSON，换备用接口');
        return post('/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151', body).then(text);
      }).then(function (t) {
        if (!isJson(t)) return fail('教务返回的不是课表数据，可能登录已过期。请重新登录教务后再点书签。');
        var raw = JSON.parse(t);
        if (!Array.isArray(raw.kbList)) return fail('教务响应缺少课表字段，请核对登录状态和课表页。');
        step('读取课表接口', true, raw.kbList.length + ' 条课程记录');
        if (!raw.kbList.length) return retry(xnm, xqm);
        function pickFields(o, keys) {
          var result = {};
          keys.forEach(function (key) {
            var value = o && o[key];
            if (typeof value === 'string' || typeof value === 'number') result[key] = value;
          });
          return result;
        }
        var keep = ['kcmc', 'kch_id', 'kch', 'xm', 'jsxm', 'cdmc', 'xqmc', 'xqj', 'jcs', 'jc', 'zcd', 'xf', 'khfsmc', 'jxbmc', 'xqh_id'];
        out.kbList = raw.kbList.map(function (o) { return pickFields(o, keep); });
        out.sjkList = (Array.isArray(raw.sjkList) ? raw.sjkList : []).map(function (o) {
          var x = pickFields(o, ['sjkcgs', 'qtkcgs', 'kcmc']);
          return x.sjkcgs || x.qtkcgs || x.kcmc || '';
        });
        var count = Object.create(null), xqh = '1', best = 0;
        out.kbList.forEach(function (o) { if (o.xqh_id) { count[o.xqh_id] = (count[o.xqh_id] || 0) + 1; if (count[o.xqh_id] > best) { best = count[o.xqh_id]; xqh = o.xqh_id; } } });
        return post('/kbcx/xskbcx_cxRjc.html?gnmkdm=N2151', 'xnm=' + xnm + '&xqm=' + xqm + '&xqh_id=' + encodeURIComponent(xqh)).then(text).then(function (r) {
          if (isJson(r)) {
            out.rjc = (JSON.parse(r) || []).map(function (o) { return pickFields(o, ['jcmc', 'qssj', 'jssj', 'rsdmc']); });
            step('读取节次时间', true, out.rjc.length + ' 节');
          } else step('读取节次时间', false, '没有返回');
        }).catch(function (e) { step('读取节次时间', false, '请求失败'); }).then(function () {
          return fetch(base + '/xtgl/index_cxAreaFive.html?localeKey=zh_CN&gnmkdm=index', { credentials: 'include', headers: { 'X-Requested-With': 'XMLHttpRequest' } }).then(text).then(function (h) {
            var calendar = h.replace(/<[^>]*>|&nbsp;|\s/g, '');
            out.calendarText = (calendar.match(/\d{4}[-–—]\d{4}学年第?[123一二三]学期[（(]\d{4}-\d{2}-\d{2}[至~～]\d{4}-\d{2}-\d{2}[）)]/g) || []).join(' ');
            step('读取校历', !!out.calendarText, out.calendarText ? '已读到' : '没有开学日期');
          }).catch(function (e) { step('读取校历', false, '请求失败'); });
        }).then(function () { show(); });
      }).catch(networkError);
    }
  }

  // ---------------------------------------------------------------- 树维 EAMS

  function unescapeJs(s) {
    return s.replace(/\\u([0-9a-fA-F]{4})/g, (_, h) => String.fromCharCode(parseInt(h, 16)))
      .replace(/\\"/g, '"').replace(/\\'/g, "'").replace(/\\n/g, '\n').replace(/\\\\/g, '\\');
  }

  function splitArgs(src, from) {
    const args = [];
    let cur = '';
    let depth = 0;
    let quote = null;
    const push = () => {
      const raw = cur.trim();
      const m = /^(["'])((?:\\.|(?!\1).)*)\1$/s.exec(raw);
      args.push(m ? { s: unescapeJs(m[2]) } : { e: raw });
      cur = '';
    };
    const limit = Math.min(src.length, from + 4000);
    for (let i = from; i < limit; i++) {
      const c = src[i];
      if (quote) {
        cur += c;
        if (c === '\\' && i + 1 < limit) { cur += src[i + 1]; i++; continue; }
        if (c === quote) quote = null;
      } else if (c === '"' || c === "'") { quote = c; cur += c; }
      else if ('([{'.includes(c)) { depth++; cur += c; }
      else if (')]}'.includes(c)) { if (depth === 0) { push(); return args; } depth--; cur += c; }
      else if (c === ',') { if (depth === 0) push(); else cur += c; }
      else cur += c;
    }
    return args;
  }

  function scriptTable(html) {
    let unitCount = Number((/unitCount\s*=\s*(\d+)/.exec(html) || [])[1]) || null;
    if (!unitCount) {
      const total = Number((/new\s+CourseTable\(\s*[^,()]+\s*,\s*(\d+)\s*\)/.exec(html) || [])[1]);
      if (total && total % 7 === 0) unitCount = total / 7;
    }
    const events = [];
    for (const m of html.matchAll(/actTeachers\s*=\s*\[(.*?)\]\s*;/gs)) events.push({ pos: m.index, kind: 0, m });
    for (const m of html.matchAll(/new\s+TaskActivity\s*\(/g)) events.push({ pos: m.index, kind: 1, m });
    for (const m of html.matchAll(/index\s*=\s*(\d+)\s*\*\s*unitCount\s*\+\s*(\d+)/g)) events.push({ pos: m.index, kind: 2, m });
    for (const m of html.matchAll(/activities\[(\d+)\]\s*\[/g)) events.push({ pos: m.index, kind: 3, m });
    events.sort((a, b) => a.pos - b.pos);
    const acts = [];
    let teachers = [];
    let current = null;
    for (const ev of events) {
      if (ev.kind === 0) {
        teachers = [...ev.m[1].matchAll(/name\s*:\s*"((?:[^"\\]|\\.)*)"/g)].map((x) => unescapeJs(x[1]));
      } else if (ev.kind === 1) {
        const args = splitArgs(html, ev.pos + ev.m[0].length);
        const w = args.findIndex((a) => a.s !== undefined && /^[01]{10,}$/.test(a.s));
        const s = (i) => (args[i] && args[i].s !== undefined ? args[i].s : '');
        let act = null;
        if (w >= 4) {
          const t = args[1];
          const teacher = t ? (t.s !== undefined ? t.s : /teacher/i.test(t.e) ? teachers.join(',') : '') : '';
          const name = s(w - 3) || s(3);
          if (name.trim()) act = { teacher, courseName: name, room: s(w - 1), weeks: s(w), slots: [] };
        }
        if (act) acts.push(act);
        current = act;
      } else if (ev.kind === 2) {
        if (current) current.slots.push([Number(ev.m[1]), Number(ev.m[2])]);
      } else if (ev.kind === 3 && unitCount) {
        const idx = Number(ev.m[1]);
        if (current) current.slots.push([Math.floor(idx / unitCount), idx % unitCount]);
      }
    }
    // 只序列化课程名、教师、教室、周位图和排课坐标，丢弃其他参数及脚本。
    const uc = unitCount || 30;
    if (!(uc >= 1 && uc <= 30)) return null;
    const cells = [];
    for (const act of acts) {
      for (const [day, section] of act.slots) {
        if (day >= 7 || section >= uc) continue;
        cells.push({ i: day * uc + section, acts: [{
          courseName: act.courseName, teacherName: act.teacher, roomName: act.room, vaildWeeks: act.weeks,
        }] });
      }
    }
    return cells.length ? { unitCount: uc, cells } : null;
  }

  function eams(list) {
    out.sys = 'eams';
    var times = [], term = '';
    list.forEach(function (w) {
      var sem = w.document.querySelector('[name="semester.id"]');
      if (sem && /^\d{1,12}$/.test(sem.value)) out.semesterId = sem.value;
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
          if (!cells.length || !(uc >= 1 && uc <= 30)) continue;
          out.live = { unitCount: uc, cells: cells };
          step('读取课表对象', true, cells.length + ' 个有课的格子');
          return show();
        }
      }
    }
    for (var f = 0; f < list.length; f++) {
      var scripts = list[f].document.scripts || [];
      var parts = [];
      for (var n = 0; n < scripts.length; n++) {
        var src = scripts[n].textContent || '';
        if (/new\s+TaskActivity\s*\(|unitCount\s*=|new\s+CourseTable\s*\(/.test(src)) parts.push(src);
      }
      var table = scriptTable(parts.join('\n').slice(0, 1500000));
      if (table) {
        out.live = table;
        step('读取课表脚本', true, table.cells.length + ' 个排课位置');
        return show();
      }
    }
    return fail('当前页面里没找到课表。请在教务里打开「我的课表」，等课表显示出来再点书签。');
  }

  // ---------------------------------------------------------------- 强智

  function qiangzhi(doc) {
    out.sys = 'qiangzhi';
    var sel = doc.getElementById('xnxq01id');
    out.termValue = sel && /^\d{4}-\d{4}-[A-Za-z0-9_-]{1,24}$/.test(sel.value) ? sel.value : '';
    var first = doc.querySelector('div.kbcontent');
    var table = doc.getElementById('kbtable') || doc.getElementById('timetable') || (first && first.closest('table'));
    if (!table) return fail('当前页面里没找到课表。请打开「学期理论课表」，等课表显示出来再点书签。');
    var parser = new DOMParser();
    out.rows = [];
    [].forEach.call(table.rows, function (tr) {
      var cells = tr.cells;
      var texts = [].map.call(cells, function (c) { return (c.innerText || c.textContent || '').trim(); });
      if (!out.header && texts.filter(function (t) { return /星期|^周[一二三四五六日天]/.test(t); }).length >= 5) { out.header = texts.map(function (t) { return (t.match(/(?:星期|周)[一二三四五六日天]/) || [''])[0]; }); return; }
      if (cells.length < 6) return;
      var row = { label: (texts[0].match(/[0-9:()（）\-~—–,，]+/g) || []).join(' ').slice(0, 80), cells: [] };
      for (var c = 1; c < cells.length; c++) {
        var blocks = [];
        [].forEach.call(cells[c].querySelectorAll('div.kbcontent'), function (div) {
          div.innerHTML.split(/-{5,}/).forEach(function (piece) {
            var d = parser.parseFromString('<body>' + piece.replace(/<br\s*\/?>/gi, '\n') + '</body>', 'text/html');
            [].forEach.call(d.querySelectorAll('script,style,input,form,textarea,select,button,[hidden]'), function (e) { e.remove(); });
            var fonts = {};
            [].forEach.call(d.querySelectorAll('font[title]'), function (f) { var title = (f.getAttribute('title').match(/老师|教师|教室|地点|周次/) || [])[0]; if (title) fonts[title] = f.textContent.replace(/\s+/g, ' ').trim(); });
            var lines = d.body.textContent.split('\n').map(function (l) { return l.trim(); }).filter(Boolean);
            if (lines.length) blocks.push({ lines: lines.slice(0, 6), fonts: fonts });
          });
        });
        row.cells.push(blocks);
      }
      out.rows.push(row);
    });
    step('读取课表表格', true, out.rows.length + ' 行');
    return show();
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
      if (onPlus) return fail('读取西浦课表接口失败。请刷新页面后再试。');
      step('读取西浦课表接口', false, '在 e-Bridge 页面里不能直接读，需要先打开个人课表页');
      out.error = '需要先打开你的个人课表页。点下面「打开个人课表页」，等课表出来后再点一次书签。';
      show(function (card, el) {
        var b = el('button', '打开个人课表页', 'width:100%;height:40px;border-radius:10px;border:1px solid #111;background:#111;color:#fff;font:inherit;font-weight:600;margin-bottom:10px;');
        b.onclick = function () { location.href = 'https://timetableplus.xjtlu.edu.cn/pt/#/' + hash; };
      });
    });
  }

  // ---------------------------------------------------------------- 新 URP

  // 原始响应含个人信息。只沿教务规定的课程容器取值，嵌套对象不能冒充字符串。
  function collectUrp(raw) {
    var fields = ['courseName', 'courseNumber', 'courseCode', 'courseNo', 'attendClassTeacher', 'teacher', 'unit',
      'classDay', 'classSessions', 'continuingSession', 'classWeek', 'weekDescription',
      'campusName', 'teachingBuildingName', 'classroomName'];
    function scalar(value) { return typeof value === 'number' || typeof value === 'string' && value.length <= 300; }
    function pick(obj) {
      var result = {};
      fields.forEach(function (key) {
        var value = obj[key];
        if (scalar(value)) result[key] = value;
        else if ((key === 'teacher' || key === 'attendClassTeacher') && Array.isArray(value)) {
          result[key] = value.filter(scalar).slice(0, 40);
        }
      });
      return result;
    }
    var list = [];
    function visit(node, depth) {
      if (!node || typeof node !== 'object' || depth > 8) return;
      if (Array.isArray(node)) {
        node.forEach(function (child) { visit(child, depth + 1); });
      } else if (node.timeAndPlaceList !== undefined || node.courseName !== undefined) {
        var course = pick(node);
        if (Array.isArray(node.timeAndPlaceList)) {
          course.timeAndPlaceList = node.timeAndPlaceList.map(function (slot) { return slot ? pick(slot) : null; });
        }
        list.push(course);
      } else {
        ['dateList', 'selectCourseList', 'xkxx', 'data', 'result'].forEach(function (key) { visit(node[key], depth + 1); });
      }
    }
    visit(raw, 0);
    if (!list.length) return false;
    out.sys = 'urp';
    out.selectCourseList = list;
    if (typeof raw.semester === 'string' && /^20\d{2}-20\d{2}-[123]$/.test(raw.semester)) out.semester = raw.semester;
    step('读取新 URP 课表', true, list.length + ' 条');
    return true;
  }

  function urpPage(w) {
    var doc = w.document;
    var pre = doc.querySelector && doc.querySelector('pre');
    var node = pre || (/^application\/json\b/i.test(doc.contentType || '') && doc.body);
    if (!node) return false;
    var text = node.textContent || '';
    if (text.length > 2097152 || !isJson(text) || !/"(?:selectCourseList|dateList|xkxx|timeAndPlaceList)"\s*:/.test(text)) return false;
    try { return collectUrp(JSON.parse(text)); } catch (e) { return false; }
  }

  function urpRequest(path) {
    var url = new URL(path, location.origin);
    if (url.origin !== location.origin || url.protocol !== 'https:') return fail('请通过学校 HTTPS 课表页读取新 URP。');
    return fetch(url.href, {
      mode: 'same-origin', credentials: 'same-origin', redirect: 'error', referrerPolicy: 'no-referrer',
      headers: { Accept: 'application/json', 'X-Requested-With': 'XMLHttpRequest' }
    }).then(function (response) {
      if (!response.ok) throw new Error();
      return response.json();
    }).then(function (raw) {
      if (!collectUrp(raw)) return fail('新 URP 没有返回排课记录，请核对学期。');
      return show();
    }).catch(function () { return fail('未读到新 URP 本学期课表，请确认已登录，或改用本地 JSON 导入。'); });
  }

  // ---------------------------------------------------------------- 认系统

  try {
    var list = windows();
    var host = location.hostname;
    if (!list.length) return fail('请登录后打开课表页。');
    if (list.some(urpPage)) return show();
    if (!nativePage) {
      for (var j = 0; j < list.length; j++) {
        var page = list[j].location || location;
        var curriculum = /^(.*?)\/student\/courseSelect\/thisSemesterCurriculum(?:\/|$)/;
        var match = curriculum.exec(page.pathname);
        if (!match && list[j].document.querySelector) {
          var link = list[j].document.querySelector('a[href*="/student/courseSelect/thisSemesterCurriculum"]');
          if (link && link.href && link.origin === location.origin) match = curriculum.exec(link.pathname);
        }
        if (match && page.origin === location.origin) {
          return urpRequest(match[1] + '/student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/curr/callback');
        }
      }
    }
    if (!nativePage && /(^|\.)xjtlu\.edu\.cn$/.test(host)) return xjtlu(list);
    if (!nativePage && (location.pathname.indexOf('/jwglxt') >= 0 || host === 'jwxt.shu.edu.cn')) return zhengfang();
    var live = list.some(function (w) { for (var k = 0; k < 6; k++) { var t = w['table' + k]; if (t && t.activities) return true; } return false; });
    if (live || list.some(function (w) {
      return [].some.call(w.document.scripts || [], function (s) { return /new\s+TaskActivity\s*\(/.test(s.textContent); });
    })) return eams(list);
    for (var i = 0; i < list.length; i++) {
      var d = list[i].document;
      if (d.querySelector('div.kbcontent') || d.getElementById('kbtable')) return qiangzhi(d);
    }
    if (/eams|\.action/.test(location.href)) return fail('这是树维教务，但当前页面里没有课表。请打开「我的课表」，等课表显示出来再点书签。');
    if (/jsxsd/.test(location.href)) return fail('这是强智教务，但当前页面里没有课表。请打开「学期理论课表」，等课表显示出来再点书签。');
    return fail('没认出这是哪所学校的课表页。请在学校教务系统里登录后再点书签。');
  } catch (e) {
    return fail('读取失败，请刷新课表后重试。');
  }
})();
