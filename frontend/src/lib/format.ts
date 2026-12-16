// All times are shown in IST (AGENTS.md conventions).
const TZ = 'Asia/Kolkata';
const parts = (iso: string | Date, opts: Intl.DateTimeFormatOptions) =>
  new Intl.DateTimeFormat('en-GB', { timeZone: TZ, ...opts }).format(typeof iso === 'string' ? new Date(iso) : iso);

/** "16 Dec" */
export const dt = (iso?: string | null) => (iso ? parts(iso, { day: 'numeric', month: 'short' }) : '—');
/** "17:40" */
export const tm = (iso?: string | null) => (iso ? parts(iso, { hour: '2-digit', minute: '2-digit', hour12: false }) : '—');
/** "16 Dec, 17:40" */
export const fdt = (iso?: string | null) => (iso ? `${dt(iso)}, ${tm(iso)}` : '—');
/** "16 Dec 2026" */
export const fd = (iso?: string | null) => (iso ? parts(iso, { day: 'numeric', month: 'short', year: 'numeric' }) : '—');
/** "Wed" */
export const wd = (iso: string) => parts(iso, { weekday: 'short' });

/** Container "TGHU 123456 7" */
export const fc = (n?: string | null) => (n ? `${n.slice(0, 4)} ${n.slice(4, 10)} ${n.slice(10)}` : '');
/** EWB "6122 2503 1188" */
export const fe = (n?: string | null) => (n ? `${n.slice(0, 4)} ${n.slice(4, 8)} ${n.slice(8)}` : '');

/** Indian grouping, whole rupees: ₹1,23,456 */
export function inr(rupees: number) {
  const neg = rupees < 0;
  const s = String(Math.round(Math.abs(rupees)));
  const last3 = s.slice(-3);
  const rest = s.slice(0, -3).replace(/\B(?=(\d{2})+(?!\d))/g, ',');
  return (neg ? '-' : '') + '₹' + (rest ? rest + ',' + last3 : last3);
}
export const inrPaise = (p: number) => inr(p / 100);

/** "3h 20m", "2d 4h" */
export function dur(ms: number) {
  ms = Math.abs(ms);
  const H = 36e5, D = 24 * H;
  const d = Math.floor(ms / D), h = Math.floor((ms % D) / H), m = Math.floor((ms % H) / 6e4);
  return d ? `${d}d ${h}h` : h ? `${h}h ${m}m` : `${m}m`;
}

export const initials = (name: string) => name.split(' ').map((x) => x[0]).join('').slice(0, 2);

/** ROAD → Road */
export const cap = (s: string) => s.charAt(0) + s.slice(1).toLowerCase();
