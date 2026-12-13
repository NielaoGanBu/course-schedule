import test from 'node:test';
import assert from 'node:assert/strict';
import { gradeStats, examStatus, scheduleChanges } from '../web/study.mjs';
import { normalizeGrades } from '../src/normalize.mjs';

test('加权 GPA 优先用教务绩点，挂科记零，等级课仅计已获学分', () => {
  const { items, summary } = normalizeGrades([
    { kcmc:'物理', xf:'3', cj:'90', jd:'3.5' },
    { kcmc:'数学', xf:'1', cj:'59' },
    { kcmc:'体育', xf:'2', cj:'通过' },
    { kcmc:'实验', xf:'2', cj:'' },
  ]);
  assert.deepEqual(gradeStats(items), { earned:5, gpa:'2.625' });
  assert.equal(+gradeStats(items).gpa, summary.weightedGpa);
  assert.equal(gradeStats([{credit:1, scoreText:'', gpa:0}]).gpa, '—');
});

test('多门模拟课按 4.5 制加权，忽略未填成绩，不增加实际学分', () => {
  assert.deepEqual(gradeStats([], [
    {credit:2,score:95}, {credit:1,score:60}, {credit:2,score:NaN}, {credit:1,score:0},
  ]), {earned:0,gpa:'2.500'});
});

test('考试从开始时刻进入进行中，到结束时刻即为已结束', () => {
  const exam = { date:'2026-12-13', start:'08:00', end:'10:00' };
  for (const [time, state] of [['07:59','upcoming'],['08:00','live'],['09:59','live'],['10:00','past']]) {
    assert.equal(examStatus(exam, exam.date, time), state);
  }
  assert.equal(examStatus({}, exam.date, '08:00'), 'pending');
  assert.equal(examStatus(exam, '2026-12-14', '07:00'), 'past');
});

const c = { name:'物理', day:1, startSection:1, endSection:2, weeks:[1,2], room:'一教' };
test('同一课程拆成多条不误报，换教室仅列受影响周次', () => {
  const split = [{...c,weeks:[2]}, {...c,weeks:[1]}];
  assert.deepEqual(scheduleChanges({courses:[c]}, {courses:split}), []);
  split[1].room = '二教';
  const diff = scheduleChanges({courses:[c]}, {courses:split});
  assert.deepEqual(diff.map(x => [x.action,x.weeks]), [['移除',[1]],['新增',[1]]]);
  assert.match(diff[1].label, /二教/);
});

test('同一时段多班和无固定时间课程分别对比', () => {
  const changes = scheduleChanges({courses:[c,{...c,classGroup:'乙班'}]}, {courses:[c],extra:['实践']});
  assert.equal(changes.length,2);
  assert.match(changes[0].label,/乙班/);
  assert.equal(changes[1].label,'实践');
});
