import { useState, type FormEvent } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api, errMsg } from '../../lib/api';
import { Bd, Modal, fv, toast } from '../../lib/ui';
import { fdt } from '../../lib/format';
import { useNow } from '../../lib/queries';
import type { Detail } from '../../lib/types';

const EVENTS = ['Departed', 'Passed', 'Arrived'];

/** RAIL-001..RAIL-006, RAIL-013: RR/FNR entered here (or from an eT-RR); station events typed by ops or from a feed. */
export function RailTab({ d }: { d: Detail }) {
  const qc = useQueryClient();
  const now = useNow();
  const [err, setErr] = useState('');
  const [busy, setBusy] = useState(false);
  const [add, setAdd] = useState(false);
  const b = d.booking;
  const link = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const f = e.currentTarget;
    setBusy(true); setErr('');
    try {
      await api.put(`/api/v1/bookings/${b.id}/rail`, { rrNo: fv(f, 'rr'), fnr: fv(f, 'fnr') });
      await qc.invalidateQueries();
      toast('RR and FNR linked. Part B filed with the RR number.');
    } catch (x) { setErr(errMsg(x)); } finally { setBusy(false); }
  };
  if (!d.rail) {
    if (b.stage === 'road1') return <p className="pad tiny">RR and FNR can be entered once the container reaches {b.originTerminal}.</p>;
    if (b.stage !== 'terminal') return <p className="pad tiny">No rail leg was recorded for this container.</p>;
    return (
      <form onSubmit={link} className="pad" style={{ display: 'grid', gap: 12, maxWidth: 580 }}>
        <p className="tiny">Or upload the eT-RR on the Rail tracker to link every container on it at once.</p>
        <div className="fg">
          <label>RR number (FOIS)<input name="rr" inputMode="numeric" placeholder="9 digits" /></label>
          <label>FNR<input name="fnr" inputMode="numeric" placeholder="11 digits" /></label>
        </div>
        {err && <p className="err" role="alert">{err}</p>}
        <div><button type="submit" disabled={busy}>{busy ? 'Linking…' : 'Link and file Part B'}</button></div>
      </form>
    );
  }
  const rk = d.rail.rake;
  const ev = [...d.rail.events].reverse();
  const running = !rk.arrivedAt;
  const nowIst = new Date(now + 5.5 * 36e5).toISOString().slice(0, 16);
  const ist = (v: string) => (v ? new Date(`${v}:00+05:30`).toISOString() : null);
  return (
    <div className="pad" style={{ display: 'grid', gap: 16 }}>
      <div className="kv">
        {([
          ['RR number', rk.rrNo], ['FNR', rk.fnr], ['EWB document no.', d.rail.docNo], ['Route', `${rk.fromStation} → ${rk.toStation}`],
          ['Rail distance', `${b.railKm} km`], ['Linked', fdt(b.railLinkedAt)], [rk.arrivedAt ? 'Arrived' : 'ETA destination', fdt(rk.arrivedAt ?? rk.eta)],
        ] as const).map(([k, v]) => <div key={k}><small>{k}</small><b className="num">{v}</b></div>)}
      </div>
      <div>
        <div className="fl" style={{ alignItems: 'center' }}>
          <h3 className="grow">Station events</h3>
          {running && <button className="sec sm" onClick={() => setAdd(true)}>Add station event</button>}
        </div>
        {ev.length ? (
          <div className="tl">
            {ev.map((y, j) => (
              <div className="ti" key={`${y.station}${y.type}${y.at}`}>
                <span className="tiny num">{fdt(y.at)}</span><span className={`dot ${j ? 'f' : ''}`} />
                <span><b className="strong">{y.type}</b> {y.station}{' '}
                  {y.source === 'MANUAL' ? <Bd c="n">Manual · {y.createdBy}</Bd> : <Bd c="o">Feed</Bd>}</span>
              </div>
            ))}
          </div>
        ) : <p className="tiny">No station report yet. Add one when the terminal or railway tells you where the train is.</p>}
      </div>
      {add && (
        <Modal title="Add station event" okLabel="Add event" onClose={() => setAdd(false)}
          onOk={async (f) => {
            await api.post(`/api/v1/bookings/${b.id}/rail/events`, { station: fv(f, 'st'), event: fv(f, 'ev'), at: ist(fv(f, 'at')), eta: ist(fv(f, 'eta')) });
            await qc.invalidateQueries();
            toast('Station event added.');
          }}>
          <p className="tiny">Applies to every container on RR {rk.rrNo}. Arrived at {rk.toStation} moves them to the destination terminal.</p>
          <label>Station<input name="st" placeholder={`e.g. Kota or ${rk.toStation}`} /></label>
          <label>Event<select name="ev" defaultValue="Passed">{EVENTS.map((x) => <option key={x}>{x}</option>)}</select></label>
          <label>Time (IST)<input name="at" type="datetime-local" defaultValue={nowIst} /></label>
          <label>New ETA (optional)<input name="eta" type="datetime-local" /></label>
        </Modal>
      )}
    </div>
  );
}
