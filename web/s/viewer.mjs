import { decodeShare, weekItems, currentWeek, lastWeek } from './codec.mjs';

const DAYS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'];
const KIND = { e: '考试', a: '日程' };
const $ = (sel) => document.querySelector(sel);

function el(tag, cls, text) {
  const n = document.createElement(tag);
  if (cls) n.className = cls;
  if (text != null) n.textContent = text;
  return n;
}

function render(items) {
  const list = $('#list');
  list.replaceChildren();
  if (!items.length) {
    list.append(el('p', 'empty', '这段时间没有课。'));
    return;
  }
  let lastDate = '';
  let group;
  for (const [date, start, end, name, room, kind] of items) {
    if (date !== lastDate) {
      lastDate = date;
      const [y, m, d] = date.split('-').map(Number);
      const day = new Date(y, m - 1, d).getDay();
      group = el('section', 'day');
      group.append(el('h2', null, `${m}月${d}日 ${DAYS[day]}`));
      list.append(group);
    }
    const row = el('div', `item${kind === 'e' ? ' exam' : ''}`);
    row.append(el('span', 'time', start && end ? `${start}–${end}` : '时间待定'));
    const main = el('div', 'main');
    main.append(el('strong', null, name));
    if (room || KIND[kind]) main.append(el('span', 'room', [KIND[kind], room].filter(Boolean).join(' · ')));
    row.append(main);
    group.append(row);
  }
}

async function main() {
  const hash = location.hash;
  try {
    const data = await decodeShare(hash);
    const who = data.n ? `${data.n} 的课表` : '课表';
    document.title = `${who} · 上理课表`;
    $('#who').textContent = who;
    const app = $('#open-app');
    app.href = `usstkb://share${hash}`;
    app.hidden = false;
    if (data.t === 'o') {
      $('#title').textContent = data.title || '';
      render(data.items || []);
    } else {
      let week = currentWeek(data);
      const last = lastWeek(data);
      const show = () => {
        $('#prev').disabled = week <= 1;
        $('#next').disabled = week >= last;
        $('#title').textContent = `第 ${week} 周 · 整学期课表`;
        render(weekItems(data, week));
      };
      $('#weeks').hidden = false;
      $('#prev').addEventListener('click', () => { if (week > 1) { week--; show(); } });
      $('#next').addEventListener('click', () => { if (week < last) { week++; show(); } });
      $('#compare-hint').hidden = false;
      show();
    }
  } catch (err) {
    $('#who').textContent = '打不开这个分享';
    $('#title').textContent = err.message || '链接可能不完整，请让对方重新分享';
  }
}

main();
