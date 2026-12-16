import { useState, type FormEvent } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api, errMsg } from '../../lib/api';
import { fv, toast } from '../../lib/ui';
import { fdt } from '../../lib/format';
import type { Detail } from '../../lib/types';

/** RAIL-001..RAIL-006: RR/FNR entered here; station events from the rail feed. */
export function RailTab({ d }: { d: Detail }) {
  const qc = useQueryClient();
  const [err, setErr] = useState('');
  const [busy, setBusy] = useState(false);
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
  return (
    <div className="pad" style={{ display: 'grid', gap: 16 }}>
      <div className="kv">
        {([
          ['RR number', rk.rrNo], ['FNR', rk.fnr], ['Route', `${rk.fromStation} → ${rk.toStation}`], ['Rail distance', `${b.railKm} km`],
          ['Linked', fdt(b.railLinkedAt)], [rk.arrivedAt ? 'Arrived' : 'ETA destination', fdt(rk.arrivedAt ?? rk.eta)],
        ] as const).map(([k, v]) => <div key={k}><small>{k}</small><b className="num">{v}</b></div>)}
      </div>
      <div>
        <h3>Station events <span className="tiny">(FOIS feed)</span></h3>
        {ev.length ? (
          <div className="tl">
            {ev.map((y, j) => (
              <div className="ti" key={`${y.station}${y.type}${y.at}`}>
                <span className="tiny num">{fdt(y.at)}</span><span className={`dot ${j ? 'f' : ''}`} />
                <span><b className="strong">{y.type}</b> {y.station}</span>
              </div>
            ))}
          </div>
        ) : <p className="tiny">Awaiting the first station report.</p>}
      </div>
    </div>
  );
}
