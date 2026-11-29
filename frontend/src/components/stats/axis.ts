/** Axis helpers for the 통계 charts. Pure, so tests cover them. */

const STEPS = [1, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10];

function magnitude(value: number) {
  return 10 ** Math.floor(Math.log10(value));
}

/** The smallest round number at or above `value` (24,500 → 25,000). */
export function niceCeil(value: number): number {
  if (value <= 0) return 0;
  const m = magnitude(value);
  const step = STEPS.find((s) => s * m >= value - 1e-9) ?? 10;
  return step * m;
}

/** The round number nearest `value` (2,778 → 3,000). */
export function niceRound(value: number): number {
  if (value <= 0) return 0;
  const m = magnitude(value);
  let best = STEPS[0] * m;
  for (const s of STEPS) if (Math.abs(s * m - value) < Math.abs(best - value)) best = s * m;
  return best;
}

/**
 * Ticks for a square-root axis from 0 to just above `max`: round values at a third and two thirds of
 * the way up the axis (a ninth and four ninths of the top), so the labels spread evenly on screen.
 */
export function sqrtTicks(max: number): number[] {
  if (max <= 0) return [0];
  const top = Math.max(1, Math.round(niceCeil(max)));
  // Whole won only: below a few won the in-between ticks would round onto 0 or each other.
  const middle = [niceRound(top / 9), niceRound((top * 4) / 9)].map(Math.round).filter((t) => t >= 1 && t < top);
  return [...new Set([0, ...middle, top])].sort((a, b) => a - b);
}

function trimZero(text: string) {
  return text.endsWith(".0") ? text.slice(0, -2) : text;
}

/** Axis label: 3,000 · 1만 · 2.5만 · 125만 · 1.2억, so two ticks never round to the same text. */
export function axisKRW(value: number): string {
  const abs = Math.abs(value);
  const sign = value < 0 ? "−" : "";
  if (abs >= 1e8) return `${sign}${trimZero((abs / 1e8).toFixed(1))}억`;
  if (abs >= 1e4) return `${sign}${trimZero((abs / 1e4).toFixed(abs >= 1e6 ? 0 : 1))}만`;
  return `${sign}${Math.round(abs).toLocaleString("ko-KR")}`;
}
