import { gradeStats } from './study.mjs';

export function setupTools({ $, el, btn, state, now, weekOf, isoDay, dateOf, md, days, periods }) {
  let grades = [], rooms = [];
  const term = $('grade-term'), building = $('building'), forecasts = $('forecasts');
  const week = $('room-week'), day = $('room-day'), from = $('room-from'), to = $('room-to');
  const queries = new Map();
  const optionList = (select, entries) => select.replaceChildren(...entries.map(([v, label]) => new Option(label, v)));
  const range = (n, label) => Array.from({ length: n }, (_, i) => [i+1, label(i+1)]);
  optionList(week, range(25, n => `第 ${n} 周`));
  optionList(day, range(7, n => days[n]));

  function row(title, sub, value) {
    const li = el('li'), info = el('div', '', title);
    info.append(el('small', '', sub));
    li.append(info, el('b', '', value));
    return li;
  }
  function selectedGrades() {
    return grades.filter(g => !term.value || g.termKey === term.value);
  }
  function calculate() {
    const items = selectedGrades();
    const stats = gradeStats(items);
    $('gpa').textContent = stats.gpa;
    $('earned').textContent = grades.length ? stats.earned : '—';
    const simulations = [...forecasts.children].map(r => {
      const [credit, score] = r.querySelectorAll('input');
      return { credit: credit.valueAsNumber, score: score.valueAsNumber };
    });
    const invalid = forecasts.querySelector('input:invalid');
    $('forecast-error').textContent = invalid ? '请输入正学分和 0–100 分的成绩。' : '';
    $('estimate').textContent = invalid ? '—' : gradeStats(items, simulations).gpa;
  }
  function addForecast() {
    const line = el('div', 'fields');
    function field(label, min, max) {
      const input = el('input');
      Object.assign(input, { type: 'number', min, max, step: 'any', placeholder: label, inputMode: 'decimal' });
      input.setAttribute('aria-label', label);
      return input;
    }
    const remove = btn('ghost icon', '×', () => { line.remove(); calculate(); });
    remove.setAttribute('aria-label', '删除模拟课程');
    line.append(field('学分', 0.01, ''), field('成绩 0–100', 0, 100), remove);
    forecasts.append(line);
  }
  $('add-forecast').onclick = addForecast;
  forecasts.oninput = calculate;
  term.onchange = () => {
    calculate();
    $('grade-list').replaceChildren(...selectedGrades().map(g => row(g.name,
      `${g.termLabel} · ${g.credit} 学分 · 绩点 ${g.scoreText && g.gpa != null ? g.gpa : '—'}`, g.scoreText || '待公布')));
  };
  building.onchange = () => {
    $('room-list').replaceChildren(...rooms.filter(r => !building.value || r.building === building.value)
      .map(r => row(r.name, [r.campus, r.building, r.type].filter(Boolean).join(' · '), r.seats ? r.seats + ' 座' : '')));
  };

  function query(api, key, validate, show) {
    const form = $(api + '-form'), status = form.querySelector('[role=status]');
    const password = form.querySelector('input'), submit = form.querySelector('button');
    let active;
    function reset() {
      active?.abort();
      active = null;
      submit.disabled = false;
      password.value = '';
      status.textContent = '';
      status.className = '';
      show([]);
    }
    queries.set(api, reset);
    form.onsubmit = async event => {
      event.preventDefault();
      const demo = state.demo && !state.username;
      const payload = { username: state.username, password: password.value };
      if (api === 'free-rooms') Object.assign(payload, state.data.term, {
        week: +week.value, day: +day.value,
        sections: Array.from({ length: to.value - from.value + 1 }, (_, i) => +from.value + i),
      });
      reset();
      const controller = active = new AbortController();
      submit.disabled = true;
      status.textContent = '正在查询…';
      try {
        const res = await fetch('api/' + (demo ? 'demo-' : '') + api, {
          signal: controller.signal, ...(demo ? {} : {
            method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(payload),
          }),
        });
        const data = await res.json().catch(() => null);
        if (active !== controller) return;
        if (!res.ok) throw new Error(data?.message || '查询失败，请稍后再试。');
        const items = data?.[key];
        if (!Array.isArray(items) || !items.every(x => x?.name && validate(x))) throw new Error('返回格式异常，请稍后重试。');
        show(items);
        status.textContent = api === 'grades'
          ? (items.length ? `共 ${items.length} 条成绩，按学分加权，未出分或无绩点的课程不参与计算。` : '暂时没有成绩记录。')
          : (items.length ? `所选时段有 ${items.length} 间空教室。` : '所选时段没有空教室，请换个时段。');
      } catch (err) {
        if (active !== controller) return;
        status.className = 'error';
        status.textContent = err instanceof TypeError ? '无法连接，请检查网络后重试。' : err.message;
      } finally {
        if (active === controller) { submit.disabled = false; active = null; }
      }
    };
  }
  query('grades', 'items', g => Number.isFinite(g.credit) && typeof g.scoreText === 'string' && g.termKey && g.termLabel && (g.gpa === null || Number.isFinite(g.gpa)), items => {
    grades = items;
    optionList(term, [['', '全部学期'], ...new Map(items.map(g => [g.termKey, g.termLabel]))]);
    term.hidden = !items.length;
    term.onchange();
  });
  query('free-rooms', 'rooms', r => typeof r.building === 'string', items => {
    rooms = items;
    const buildings = [...new Set(items.map(r => r.building))];
    optionList(building, [['', '全部教学楼'], ...buildings.map(name => [name, name])]);
    building.hidden = !items.length;
    building.onchange();
  });

  function changeSlot(event) {
    if (+from.value > +to.value) {
      if (event?.target === to) from.value = to.value;
      else to.value = from.value;
    }
    queries.get('free-rooms')();
    const date = dateOf(+week.value, +day.value);
    $('room-date').textContent = [date && md(date), '默认校区', `第 ${from.value}–${to.value} 节`].filter(Boolean).join(' · ');
  }
  for (const field of [week,day,from,to]) field.onchange = changeSlot;

  return function resetTools() {
    for (const reset of queries.values()) reset();
    forecasts.replaceChildren();
    addForecast();
    $('simulate').open = false;
    calculate();
    if (!state.data) return;
    const demo = state.demo && !state.username;
    for (const note of document.querySelectorAll('.auth-note')) {
      note.textContent = demo ? '演示数据' : `学号 ${state.username} · 密码仅用于本次查询`;
      note.parentNode.querySelector('input').disabled = demo;
      note.parentNode.querySelector('input').hidden = demo;
    }
    week.value = Math.max(1, Math.min(25, weekOf(now()) ?? 1));
    day.value = isoDay(now());
    const slots = range(Math.min(16, Math.max(13, ...periods().map(p => p.n))), n => `第 ${n} 节`);
    optionList(from, slots);
    optionList(to, slots);
    to.value = 2;
    changeSlot();
  };
}
