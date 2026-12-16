import { useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { api } from '../../lib/api';
import { Bd, ErrorBox, Loading } from '../../lib/ui';
import { fc, fdt, fe } from '../../lib/format';
import type { TrackerRow } from '../../lib/types';

/** RAIL-008, RAIL-009. */
export function RailPage() {
  const nav = useNavigate();
  const [p, setP] = useSearchParams();
  const f = p.get('status') ?? 'all';
  const [q, setQ] = useState('');
  const list = useQuery({ queryKey: ['tracker'], queryFn: () => api.get<TrackerRow[]>('/api/v1/rail/tracker'), refetchInterval: 60_000 });
  const n = q.toLowerCase().replace(/\s/g, '');
  const base = (list.data ?? []).filter((r) => !n || [r.containerNo, r.ewbNo, r.invoiceNo, r.rrNo, r.fnr].join('').toLowerCase().includes(n));
  const is = (r: TrackerRow, k: string) => k === 'all' || r.status.toLowerCase() === k;
  const rows = base.filter((r) => is(r, f));
  const setF = (k: string) => setP(k === 'all' ? {} : { status: k });
  return (
    <>
      <div className="ph"><div><h1>Rail tracker</h1><p className="sub">Every container on a train, with its latest FOIS station report. RR and FNR are entered in each booking's Rail tab.</p></div></div>
      <div className="fl" style={{ alignItems: 'center' }}>
        {[['all', 'All'], ['running', 'Running'], ['arrived', 'Arrived']].map(([k, t]) => (
          <button key={k} className={`pill ${f === k ? 'on' : ''}`} onClick={() => setF(k)}>{t} <span className="num">{base.filter((r) => is(r, k)).length}</span></button>
        ))}
        <div style={{ flex: '1 1 240px', maxWidth: 340, marginLeft: 'auto' }}>
          <input aria-label="Search rail tracker" placeholder="Search container, EWB, RR or FNR" value={q} onChange={(e) => setQ(e.target.value)} />
        </div>
      </div>
      <section className="card scroll">
        {list.isPending ? <Loading /> : list.error ? <ErrorBox e={list.error} /> : (
          <table>
            <thead><tr><th>Container</th><th>e-Way Bill</th><th>RR / FNR</th><th>From → To</th><th>Last station</th><th>ETA</th><th>Status</th></tr></thead>
            <tbody>
              {rows.map((r) => {
                const arr = r.status === 'Arrived';
                return (
                  <tr key={r.bookingId} className="click" onClick={() => nav(`/bookings/${r.bookingId}/rail`)}>
                    <td><span className="strong num">{fc(r.containerNo)}</span></td>
                    <td className="num">{fe(r.ewbNo)}<div className="tiny">Inv {r.invoiceNo}</div></td>
                    <td><span className="num">RR {r.rrNo}</span><div className="tiny num">FNR {r.fnr}</div></td>
                    <td>{r.fromStation} → {r.toStation}</td>
                    <td>{r.lastStation ?? r.fromStation}<div className="tiny">{r.lastEventAt ? <span style={{ whiteSpace: 'nowrap' }}>{fdt(r.lastEventAt)}</span> : 'Awaiting first report'}</div></td>
                    <td className="num" style={{ whiteSpace: 'nowrap' }}>{arr || !r.eta ? <span className="tiny">—</span> : fdt(r.eta)}</td>
                    <td>{arr ? <Bd c="g">Arrived</Bd> : <Bd c="o">Running</Bd>}</td>
                  </tr>
                );
              })}
              {!rows.length && <tr><td colSpan={7} className="tiny">No containers on rail match.</td></tr>}
            </tbody>
          </table>
        )}
      </section>
    </>
  );
}
