import { Bd } from '../../lib/ui';
import { dur, fdt } from '../../lib/format';
import { STAGES, type StageKey, type Upcoming } from '../../lib/types';

const H = 36e5;

/** Four-segment leg bar: first mile, terminal, rail (+ dest. terminal), last mile. */
export function Legs({ stage }: { stage: StageKey }) {
  const i = STAGES.indexOf(stage);
  const seg = [[0], [1], [2, 3], [4]];
  return (
    <div className="legs" aria-hidden="true">
      {seg.map((s, k) => <i key={k} className={i > Math.max(...s) ? 'd' : s.includes(i) ? 'c' : ''} />)}
    </div>
  );
}

export function stageText(stage: StageKey, o: { originTerminal: string; destTerminal: string; vehicle?: string | null; lastStation?: string | null }) {
  switch (stage) {
    case 'road1': return o.vehicle ? `First mile · ${o.vehicle}` : 'First mile';
    case 'terminal': return `At ${o.originTerminal}`;
    case 'rail': return o.lastStation ? `On rail · ${o.lastStation}` : 'On rail';
    case 'arrived': return `At ${o.destTerminal}`;
    case 'road2': return o.vehicle ? `Last mile · ${o.vehicle}` : 'Last mile';
    default: return 'Delivered';
  }
}

/** EWB validity badge (EWB spec: Valid / Expires in / Expired · to extend / Lapsed / Closed). */
export function EwbBadge({ expiresAt, open, now }: { expiresAt: string; open: boolean; now: number }) {
  const x = Date.parse(expiresAt);
  if (!open) return <Bd c="n">Closed</Bd>;
  if (now > x + 8 * H) return <Bd c="r">Lapsed</Bd>;
  if (now > x) return <Bd c="r">Expired · {dur(x + 8 * H - now)} to extend</Bd>;
  if (x - now <= 24 * H) return <Bd c="a">Expires in {dur(x - now)}</Bd>;
  return <Bd c="g">Valid {dur(x - now)}</Bd>;
}

/** Auto-extend status as computed by the server (EXT spec). */
export const ExtStatus = ({ u }: { u: Upcoming | null }) => (u ? <Bd c={u.statusTone}>{u.status}</Bd> : <Bd c="n">Closed</Bd>);

export const windowText = (expiresAt: string) => {
  const x = Date.parse(expiresAt);
  return `${fdt(new Date(x - 8 * H).toISOString())} to ${fdt(new Date(x + 8 * H).toISOString())}`;
};
