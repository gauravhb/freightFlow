import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useQueryClient } from '@tanstack/react-query';
import { api, errMsg } from '../../lib/api';
import { Bd, ErrorBox, Loading, toast } from '../../lib/ui';
import { dur, fc, fdt } from '../../lib/format';
import { useExceptions, useNow } from '../../lib/queries';
import type { Exc } from '../../lib/types';

const TYPES: [Exc['type'], string][] = [['PARTB', 'Part B not updated'], ['EXTFAIL', 'Auto-extension failed'], ['DWELL', 'Over free time']];

/** Runs the exception's own action: File Part B, Retry extension or Acknowledge (EXC-001..EXC-005). */
export async function fixException(x: Exc) {
  if (x.type === 'PARTB') return api.post(`/api/v1/bookings/${x.bookingId}/ewb/partb`);
  if (x.type === 'EXTFAIL') return api.post(`/api/v1/bookings/${x.bookingId}/ewb/extend`);
  return api.post('/api/v1/exceptions/ack', { keys: [x.key] });
}
const DONE: Record<Exc['type'], string> = { PARTB: 'Part B filed.', EXTFAIL: 'Extension filed.', DWELL: 'Acknowledged.' };

export function ExcRow({ x, compact, checked, onCheck }: { x: Exc; compact?: boolean; checked?: boolean; onCheck?: (v: boolean) => void }) {
  const qc = useQueryClient();
  const now = useNow();
  const [busy, setBusy] = useState(false);
  const fix = async () => {
    setBusy(true);
    try { await fixException(x); toast(DONE[x.type]); } catch (e) { toast(errMsg(e)); } finally { await qc.invalidateQueries(); setBusy(false); }
  };
  return (
    <div className="row" data-type={x.type}>
      {!compact && onCheck && (
        x.type === 'DWELL'
          ? <input type="checkbox" checked={!!checked} onChange={(e) => onCheck(e.target.checked)} aria-label={`Select ${fc(x.containerNo)}`} />
          : <span style={{ width: 16 }} />
      )}
      <Bd c={x.tone}>{x.title}</Bd>
      <Link to={`/bookings/${x.bookingId}`} className="strong num">{fc(x.containerNo)}</Link>
      <span className="tiny fill ell" title={x.detail}>{x.detail}{!compact && <> · {x.bookingNo} · since {fdt(x.since)} ({dur(now - Date.parse(x.since))})</>}</span>
      <button className="sec sm" onClick={fix} disabled={busy}>{busy ? 'Working…' : x.action}</button>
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
  const ackable = L.filter((x) => x.type === 'DWELL');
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
      <div className="ph"><div><h1>Exceptions</h1><p className="sub">Only what needs a person. Part B and extension items clear themselves once filed; Over free time items can be acknowledged together.</p></div></div>
      <div className="fl">
        <button className={`pill ${f === 'all' ? 'on' : ''}`} onClick={() => setP({})}>All <span className="num">{all.length}</span></button>
        {TYPES.map(([k, t]) => (
          <button key={k} className={`pill ${f === k ? 'on' : ''}`} onClick={() => setP({ type: k })}>{t} <span className="num">{all.filter((x) => x.type === k).length}</span></button>
        ))}
      </div>
      <section className="card">
        <div className="row" style={{ background: '#FBF9F4' }}>
          <input type="checkbox" aria-label="Select all Over free time"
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
          <span className="tiny grow" style={{ color: '#D6D8C4' }}>Over free time items are acknowledged until the container moves.</span>
          <button className="sec" onClick={() => setSel(new Set())}>Clear</button>
          <button onClick={bulk} disabled={busy}>Acknowledge selected</button>
        </div>
      )}
    </>
  );
}
