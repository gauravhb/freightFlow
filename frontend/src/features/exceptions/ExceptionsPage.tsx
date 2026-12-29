import { useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useQueryClient } from '@tanstack/react-query';
import { api, errMsg } from '../../lib/api';
import { Bd, ErrorBox, Loading, toast } from '../../lib/ui';
import { dur, fc, fdt, fe } from '../../lib/format';
import { useExceptions, useNow } from '../../lib/queries';
import type { Exc, ExcType } from '../../lib/types';

const TYPES: [ExcType, string][] = [
  ['PARTB', 'EWB gap'], ['EXPIRING', 'Expiring < 24 h'], ['WINDOW_OFF', 'Window off'], ['LAPSED', 'Lapsed'],
  ['STALE', 'Location stale'], ['DWELL', 'Dwell'], ['RR_ALERT', 'RR alert'], ['NOT_ASSIGNED', 'Not assigned'],
];

/** The item's own fix (EXC-001..EXC-008): file Part B or extend; other fixes open the right booking tab. */
export async function fixException(x: Exc, nav: (to: string) => void) {
  if (x.action === 'File Part B') return api.post(`/api/v1/bookings/${x.bookingId}/ewb/partb`);
  if (x.action === 'Extend now' || x.action === 'Retry extension') return api.post(`/api/v1/bookings/${x.bookingId}/ewb/extend`);
  if (x.action === 'Add location') return nav(`/bookings/${x.bookingId}/loc`);
  if (x.action === 'Correct RR') return nav(`/bookings/${x.bookingId}/rail`);
  return api.post('/api/v1/exceptions/ack', { keys: [x.key] });
}
const DONE: Record<string, string> = { 'File Part B': 'Part B filed.', 'Extend now': 'Extension filed.', 'Retry extension': 'Extension filed.' };

export function ExcRow({ x, compact, checked, onCheck }: { x: Exc; compact?: boolean; checked?: boolean; onCheck?: (v: boolean) => void }) {
  const qc = useQueryClient();
  const now = useNow();
  const nav = useNavigate();
  const [busy, setBusy] = useState(false);
  const act = async (f: () => Promise<unknown>, ok?: string) => {
    setBusy(true);
    try { await f(); if (ok) toast(ok); } catch (e) { toast(errMsg(e)); } finally { await qc.invalidateQueries(); setBusy(false); }
  };
  const navs = x.action === 'Add location' || x.action === 'Correct RR';
  const label = x.action ?? 'Acknowledge';
  return (
    <div className="row" data-type={x.type}>
      {!compact && onCheck && (
        x.ackable
          ? <input type="checkbox" checked={!!checked} onChange={(e) => onCheck(e.target.checked)} aria-label={`Select ${x.containerNo ? fc(x.containerNo) : x.ewbNo}`} />
          : <span style={{ width: 16 }} />
      )}
      <Bd c={x.tone}>{x.title}</Bd>
      {x.bookingId
        ? <Link to={`/bookings/${x.bookingId}`} className="strong num">{fc(x.containerNo!)}</Link>
        : <span className="strong num">EWB {fe(x.ewbNo)}</span>}
      <span className="tiny fill ell" title={x.detail}>{x.detail}{!compact && <>{x.bookingNo && <> · {x.bookingNo}</>} · since {fdt(x.since)} ({dur(now - Date.parse(x.since))})</>}</span>
      {!compact && (x.owner
        ? <span className="tiny" title="Owner">{x.owner}</span>
        : <button className="ghost sm" disabled={busy} onClick={() => act(() => api.post('/api/v1/exceptions/take', { key: x.key }), 'You own this item.')}>Take</button>)}
      {x.action && x.ackable && !compact && <button className="ghost sm" disabled={busy} onClick={() => act(() => api.post('/api/v1/exceptions/ack', { keys: [x.key] }), 'Acknowledged.')}>Acknowledge</button>}
      <button className="sec sm" disabled={busy}
        onClick={() => (navs ? fixException(x, nav) : act(() => fixException(x, nav), DONE[label] ?? 'Acknowledged.'))}>{busy ? 'Working…' : label}</button>
    </div>
  );
}

/** EXC-006..EXC-008. */
export function ExceptionsPage() {
  const q = useExceptions();
  const qc = useQueryClient();
  const [p, setP] = useSearchParams();
  const f = p.get('type') ?? 'all';
  const [sel, setSel] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);
  if (q.isPending) return <Loading />;
  if (q.error) return <ErrorBox e={q.error} />;
  const all = q.data;
  const L = all.filter((x) => f === 'all' || x.type === f);
  const ackable = L.filter((x) => x.ackable);
  const chosen = [...sel].filter((k) => all.some((x) => x.key === k));
  const toggle = (k: string, v: boolean) => { const n = new Set(sel); if (v) n.add(k); else n.delete(k); setSel(n); };
  const bulk = async () => {
    setBusy(true);
    try {
      const r = await api.post<{ acknowledged: number }>('/api/v1/exceptions/ack', { keys: chosen });
      toast(`${r.acknowledged} acknowledged.`);
      setSel(new Set());
    } catch (e) { toast(errMsg(e)); } finally { await qc.invalidateQueries(); setBusy(false); }
  };
  return (
    <>
      <div className="ph"><div><h1>Exceptions</h1><p className="sub">Only what needs a person. Items clear themselves once fixed. Warnings can be acknowledged, one by one or together; Take makes an item yours.</p></div></div>
      <div className="fl">
        <button className={`pill ${f === 'all' ? 'on' : ''}`} onClick={() => setP({})}>All <span className="num">{all.length}</span></button>
        {TYPES.map(([k, t]) => (
          <button key={k} className={`pill ${f === k ? 'on' : ''}`} onClick={() => setP({ type: k })}>{t} <span className="num">{all.filter((x) => x.type === k).length}</span></button>
        ))}
      </div>
      <section className="card">
        <div className="row" style={{ background: '#FBF9F4' }}>
          <input type="checkbox" aria-label="Select all that can be acknowledged"
            disabled={!ackable.length}
            checked={!!ackable.length && ackable.every((x) => sel.has(x.key))}
            onChange={(e) => setSel(e.target.checked ? new Set(ackable.map((x) => x.key)) : new Set())} />
          <span className="tiny strong grow">{L.length} item{L.length === 1 ? '' : 's'}</span>
        </div>
        {L.length ? L.map((x) => <ExcRow key={x.key} x={x} checked={sel.has(x.key)} onCheck={(v) => toggle(x.key, v)} />) : <p className="pad tiny">All clear.</p>}
      </section>
      {chosen.length > 0 && (
        <div className="bulk">
          <span className="strong" style={{ color: '#fff' }}>{chosen.length} selected</span>
          <span className="tiny grow" style={{ color: '#D6D8C4' }}>Acknowledged items stay hidden until something changes.</span>
          <button className="sec" onClick={() => setSel(new Set())}>Clear</button>
          <button onClick={bulk} disabled={busy}>Acknowledge selected</button>
        </div>
      )}
    </>
  );
}
