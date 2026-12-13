/**
 * 上海理工大学绩点换算兜底，满绩 4.5（《全日制本科生学籍管理细则》上理工〔2016〕156 号第十七条）：
 * 95–100 → 4.5，90–94 → 4.0，85–89 → 3.5，80–84 → 3.0，75–79 → 2.5，70–74 → 2.0，61–69 → 1.5，60 → 1.0，≤59 → 0。
 * 教务返回 jd 时一律用教务的 jd（实测与上表一致）；这里只在 jd 为空时兜底。
 * 等级制（优秀、良好等）细则里没有一一对应的绩点，不猜：只有不及格类记 0，其余不计入绩点。
 */
export function usstGpaFromScore(scoreText) {
  const t = String(scoreText ?? '').trim();
  if (!t) return null;
  if (/^(不及格|不合格|缺考)$/.test(t)) return 0;
  const n = Number(t);
  if (!Number.isFinite(n)) return null;
  if (n >= 95) return 4.5;
  if (n >= 90) return 4.0;
  if (n >= 85) return 3.5;
  if (n >= 80) return 3.0;
  if (n >= 75) return 2.5;
  if (n >= 70) return 2.0;
  if (n > 60) return 1.5;
  if (n >= 60) return 1.0;
  return 0.0;
}
